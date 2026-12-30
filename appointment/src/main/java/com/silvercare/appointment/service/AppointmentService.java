package com.silvercare.appointment.service;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.silvercare.appointment.common.BusinessException;
import com.silvercare.appointment.common.ErrorCode;
import com.silvercare.appointment.dto.AlternativesView;
import com.silvercare.appointment.dto.AppointmentView;
import com.silvercare.appointment.dto.AppointmentView.EventView;
import com.silvercare.appointment.dto.BookAppointmentRequest;
import com.silvercare.appointment.dto.BookResult;
import com.silvercare.appointment.dto.CancelRequest;
import com.silvercare.appointment.dto.CancelResult;
import com.silvercare.appointment.dto.HealthView;
import com.silvercare.appointment.dto.ListResults.AppointmentListResult;
import com.silvercare.appointment.dto.RescheduleRequest;
import com.silvercare.appointment.dto.RescheduleResult;
import com.silvercare.appointment.dto.ServiceResult;
import com.silvercare.appointment.dto.SlotView;
import com.silvercare.appointment.model.Appointment;
import com.silvercare.appointment.model.AppointmentStatus;
import com.silvercare.appointment.model.Department;
import com.silvercare.appointment.model.Hospital;
import com.silvercare.appointment.model.Slot;
import com.silvercare.appointment.model.SlotStatus;
import com.silvercare.appointment.repository.AppointmentEventRepository;
import com.silvercare.appointment.repository.AppointmentRepository;
import com.silvercare.appointment.repository.DepartmentRepository;
import com.silvercare.appointment.repository.HospitalRepository;
import com.silvercare.appointment.repository.SequenceRepository;
import com.silvercare.appointment.repository.SlotRepository;

/**
 * 预约核心服务：预约、改期、取消、查询。
 *
 * <p>关键规则（对应任务要求与项目规范）：
 * <ul>
 *   <li>预约写入与号源扣减在同一事务内完成；预约成功才扣减号源，取消后恢复；</li>
 *   <li>提交前复查余量：{@code UPDATE ... WHERE booked < capacity} 条件更新，并发抢最后一个号源只有一人成功；</li>
 *   <li>确认编号 {@code confirmId} 去重：重复提交同一确认编号只办理一次，返回首次办理结果（replayed=true）；</li>
 *   <li>重复预约拦截：同一就诊人、同一医院、同一科室、同一日期只允许一个有效预约；</li>
 *   <li>失败时返回明确的错误码、中文原因，无号时附带可选日期与时段（alternatives）。</li>
 * </ul>
 */
@Service
public class AppointmentService {

    /** 同一就诊人同时持有的有效预约上限。 */
    public static final int MAX_ACTIVE_APPOINTMENTS = 5;
    /** 预约成功后的就诊提示。 */
    public static final String NEXT_STEPS = "请于就诊当日携带身份证、医保卡及既往病历，提前 15 分钟到达科室分诊台报到";

    private static final Logger log = LoggerFactory.getLogger(AppointmentService.class);
    private static final DateTimeFormatter BASIC_DATE = DateTimeFormatter.BASIC_ISO_DATE;

    private final AppointmentRepository appointmentRepository;
    private final AppointmentEventRepository eventRepository;
    private final SlotRepository slotRepository;
    private final DepartmentRepository departmentRepository;
    private final HospitalRepository hospitalRepository;
    private final SequenceRepository sequenceRepository;
    private final SlotQueryService slotQueryService;
    private final MockDataService mockDataService;
    private final Clock clock;
    private final TransactionTemplate txTemplate;

    public AppointmentService(AppointmentRepository appointmentRepository,
                              AppointmentEventRepository eventRepository,
                              SlotRepository slotRepository,
                              DepartmentRepository departmentRepository,
                              HospitalRepository hospitalRepository,
                              SequenceRepository sequenceRepository,
                              SlotQueryService slotQueryService,
                              MockDataService mockDataService,
                              Clock clock,
                              PlatformTransactionManager transactionManager) {
        this.appointmentRepository = appointmentRepository;
        this.eventRepository = eventRepository;
        this.slotRepository = slotRepository;
        this.departmentRepository = departmentRepository;
        this.hospitalRepository = hospitalRepository;
        this.sequenceRepository = sequenceRepository;
        this.slotQueryService = slotQueryService;
        this.mockDataService = mockDataService;
        this.clock = clock;
        this.txTemplate = new TransactionTemplate(transactionManager);
    }

    // ================================================================== 预约
    /**
     * 预约。若 {@code confirmId} 已办理成功则直接回放首次结果，不再扣减号源。
     */
    public ServiceResult<BookResult> book(BookAppointmentRequest req) {
        String confirmId = trimToNull(req.confirmId());
        if (confirmId != null) {
            Optional<Appointment> existing = appointmentRepository.findByConfirmId(confirmId);
            if (existing.isPresent()) {
                return replay(existing.get());
            }
        }
        try {
            BookResult result = txTemplate.execute(status -> doBook(req, confirmId));
            if (result == null) {
                throw new BusinessException(ErrorCode.INTERNAL_ERROR, "预约办理失败，请稍后重试");
            }
            return new ServiceResult<>(bookMessage(result), result);
        } catch (ConfirmReplayException ex) {
            Appointment existing = appointmentRepository.findByConfirmId(ex.confirmId)
                    .orElseThrow(() -> new BusinessException(ErrorCode.INTERNAL_ERROR, "确认编号回放失败，请稍后重试"));
            return replay(existing);
        } catch (DataIntegrityViolationException ex) {
            // 并发下同一确认编号在唯一约束处冲突：回放已成功的预约（数据库已回滚本次事务，不会重复扣减）
            if (confirmId != null) {
                Optional<Appointment> existing = appointmentRepository.findByConfirmId(confirmId);
                if (existing.isPresent()) {
                    return replay(existing.get());
                }
            }
            throw ex;
        }
    }

    private BookResult doBook(BookAppointmentRequest req, String confirmId) {
        // 事务内再次核对确认编号：若上一笔相同确认编号的请求刚提交，这里直接回放，避免误报重复预约
        if (confirmId != null && appointmentRepository.findByConfirmId(confirmId).isPresent()) {
            throw new ConfirmReplayException(confirmId);
        }
        LocalDateTime now = LocalDateTime.now(clock);
        Hospital hospital = slotQueryService.requireHospital(req.hospitalId());
        Department department = slotQueryService.requireDepartment(req.departmentId(), req.hospitalId());
        Slot slot = slotQueryService.requireSlot(req.slotId());
        if (!slot.hospitalId().equals(req.hospitalId()) || !slot.departmentId().equals(req.departmentId())) {
            throw new BusinessException(ErrorCode.SLOT_DEPARTMENT_MISMATCH,
                    "号源 " + slot.id() + " 不属于 " + hospital.name() + "·" + department.name() + "，请重新选择时段",
                    dataOf("slotId", slot.id(), "slotHospitalId", slot.hospitalId(), "slotDepartmentId",
                            slot.departmentId(), "hospitalId", req.hospitalId(), "departmentId", req.departmentId()));
        }
        slotQueryService.checkDateInWindow(slot.slotDate(), "预约");
        if (slot.status() == SlotStatus.CLOSED) {
            throw slotUnavailableError(ErrorCode.SLOT_CLOSED, hospital, department, slot, false);
        }
        if (!slot.available()) {
            throw slotUnavailableError(ErrorCode.SLOT_FULL, hospital, department, slot, false);
        }

        // 重复预约拦截：同一就诊人 + 同一医院 + 同一科室 + 同一日期 仅允许一个有效预约
        Optional<Appointment> duplicate = appointmentRepository.findActiveDuplicate(req.userId(), req.hospitalId(),
                req.departmentId(), slot.slotDate(), null);
        if (duplicate.isPresent()) {
            // 若命中的正是同一确认编号刚提交的预约，按幂等回放处理；否则视为重复预约拦截
            if (confirmId != null && appointmentRepository.findByConfirmId(confirmId).isPresent()) {
                throw new ConfirmReplayException(confirmId);
            }
            throw duplicateError(req.patientName(), department, slot.slotDate(), duplicate.get());
        }

        // 有效预约上限
        int activeCount = appointmentRepository.countActiveByUser(req.userId());
        if (activeCount >= MAX_ACTIVE_APPOINTMENTS) {
            throw new BusinessException(ErrorCode.ACTIVE_LIMIT_EXCEEDED,
                    "就诊人当前已有 " + activeCount + " 个有效预约，达到上限（" + MAX_ACTIVE_APPOINTMENTS + " 个），请先取消不用的预约",
                    dataOf("userId", req.userId(), "activeCount", activeCount, "limit", MAX_ACTIVE_APPOINTMENTS));
        }

        // 提交前复查余量并原子扣减：条件更新同时持有号源行锁，串行化同一号源的并发预约
        int updated = slotRepository.tryReserve(slot.id(), now);
        if (updated == 0) {
            if (confirmId != null && appointmentRepository.findByConfirmId(confirmId).isPresent()) {
                throw new ConfirmReplayException(confirmId);
            }
            Slot fresh = slotQueryService.requireSlot(slot.id());
            ErrorCode code = fresh.status() == SlotStatus.CLOSED ? ErrorCode.SLOT_CLOSED : ErrorCode.SLOT_FULL;
            throw slotUnavailableError(code, hospital, department, fresh, false);
        }
        if (confirmId != null) {
            // 拿到号源行锁后再次核对确认编号，避免同一确认编号的并发提交造成二次扣减（抛出后事务回滚）
            if (appointmentRepository.findByConfirmId(confirmId).isPresent()) {
                throw new ConfirmReplayException(confirmId);
            }
        }

        long seq = sequenceRepository.next(MockDataService.SEQ_APPOINTMENT_NO);
        String appointmentNo = "APT-" + slotQueryService.today().format(BASIC_DATE) + "-" + String.format("%04d", seq);
        Appointment appointment = new Appointment(null, appointmentNo, req.userId(), req.patientName(), req.phone(),
                hospital.id(), hospital.name(), department.id(), department.name(), slot.id(), slot.slotDate(),
                slot.period(), slot.startTime(), slot.endTime(), slot.doctor(), department.location(),
                AppointmentStatus.CONFIRMED, confirmId, 0, trimToNull(req.remark()), null, null, now, now);
        long id = appointmentRepository.insert(appointment);
        eventRepository.insert(id, "BOOK", null, slot.id(),
                "预约 " + slot.slotDate() + " " + slot.period().label() + " " + slot.startTime() + "-"
                        + slot.endTime() + " " + slot.doctor(), now);

        Appointment saved = requireAppointment(appointmentNo);
        Slot reserved = slotQueryService.requireSlot(slot.id());
        return new BookResult(view(saved), slotQueryService.toSlotView(reserved), false, NEXT_STEPS);
    }

    private ServiceResult<BookResult> replay(Appointment existing) {
        Slot slot = slotQueryService.requireSlot(existing.slotId());
        BookResult result = new BookResult(view(existing), slotQueryService.toSlotView(slot), true, NEXT_STEPS);
        String message = "该确认编号已办理成功，未重复扣减号源：" + existing.patientName() + " 已预约 "
                + existing.hospitalName() + " " + existing.departmentName() + "，" + existing.appointmentDate()
                + "（" + SlotQueryService.weekday(existing.appointmentDate()) + "）" + existing.period().label() + " "
                + existing.startTime() + "-" + existing.endTime() + "，" + existing.doctor() + "，预约单号 "
                + existing.appointmentNo();
        log.info("确认编号重复提交，回放首次办理结果：appointmentNo={}", existing.appointmentNo());
        return new ServiceResult<>(message, result);
    }

    private String bookMessage(BookResult result) {
        AppointmentView a = result.appointment();
        return "预约成功：" + a.patientName() + " 已预约 " + a.hospitalName() + " " + a.departmentName() + "，"
                + a.date() + "（" + a.weekday() + "）" + a.period() + " " + a.startTime() + "-" + a.endTime() + "，"
                + a.doctor() + "，地点 " + a.location() + "，预约单号 " + a.appointmentNo();
    }

    // ================================================================== 改期
    /** 改期：同一医院同一科室内调整到其他号源时段，同步释放原号源并扣减新号源。 */
    public ServiceResult<RescheduleResult> reschedule(String appointmentNo, RescheduleRequest req) {
        LocalDateTime now = LocalDateTime.now(clock);
        RescheduleResult result = txTemplate.execute(status -> doReschedule(appointmentNo, req, now));
        if (result == null) {
            throw new BusinessException(ErrorCode.INTERNAL_ERROR, "改期办理失败，请稍后重试");
        }
        AppointmentView a = result.appointment();
        String message = "改期成功：" + a.appointmentNo() + " 已由 " + result.releasedSlot().date() + " "
                + result.releasedSlot().startTime() + "-" + result.releasedSlot().endTime() + " 调整为 " + a.date() + "（"
                + a.weekday() + "）" + a.period() + " " + a.startTime() + "-" + a.endTime() + " " + a.doctor()
                + "；原时段号源已释放（余量 " + result.releasedSlot().remaining() + "），新时段余量 "
                + result.newSlot().remaining();
        log.info("改期成功：appointmentNo={}，{} -> {}", appointmentNo, result.releasedSlot().slotId(),
                result.newSlot().slotId());
        return new ServiceResult<>(message, result);
    }

    private RescheduleResult doReschedule(String appointmentNo, RescheduleRequest req, LocalDateTime now) {
        Appointment appt = requireAppointment(appointmentNo);
        requireActive(appt, "改期");
        Slot newSlot = slotQueryService.requireSlot(req.newSlotId());
        if (newSlot.id().equals(appt.slotId())) {
            throw new BusinessException(ErrorCode.SAME_SLOT_RESCHEDULE, "新号源与原号源相同，无需改期",
                    dataOf("appointmentNo", appt.appointmentNo(), "slotId", newSlot.id()));
        }
        if (!newSlot.hospitalId().equals(appt.hospitalId()) || !newSlot.departmentId().equals(appt.departmentId())) {
            throw new BusinessException(ErrorCode.RESCHEDULE_DEPT_MISMATCH,
                    "改期仅支持同一医院同一科室内的时段调整；如需更换医院或科室，请取消后重新预约",
                    dataOf("appointmentNo", appt.appointmentNo(), "appointmentHospitalId", appt.hospitalId(),
                            "appointmentDepartmentId", appt.departmentId(), "newSlotHospitalId", newSlot.hospitalId(),
                            "newSlotDepartmentId", newSlot.departmentId()));
        }
        slotQueryService.checkDateInWindow(newSlot.slotDate(), "改期");

        Hospital hospital = slotQueryService.requireHospital(newSlot.hospitalId());
        Department department = slotQueryService.requireDepartment(newSlot.departmentId(), newSlot.hospitalId());
        if (newSlot.status() == SlotStatus.CLOSED) {
            throw slotUnavailableError(ErrorCode.SLOT_CLOSED, hospital, department, newSlot, true);
        }
        if (!newSlot.available()) {
            throw slotUnavailableError(ErrorCode.SLOT_FULL, hospital, department, newSlot, true);
        }

        Optional<Appointment> duplicate = appointmentRepository.findActiveDuplicate(appt.userId(), appt.hospitalId(),
                appt.departmentId(), newSlot.slotDate(), appt.id());
        if (duplicate.isPresent()) {
            throw new BusinessException(ErrorCode.DUPLICATE_APPOINTMENT,
                    "就诊人 " + appt.patientName() + " 于 " + newSlot.slotDate() + " 在该科室已有其他有效预约（预约单 "
                            + duplicate.get().appointmentNo() + "），不能改期到同一天的另一个时段",
                    dataOf("existingAppointment", view(duplicate.get()),
                            "duplicateRule", "同一就诊人 + 同一医院 + 同一科室 + 同一日期 仅允许一个有效预约"));
        }

        int updated = slotRepository.tryReserve(newSlot.id(), now);
        if (updated == 0) {
            Slot fresh = slotQueryService.requireSlot(newSlot.id());
            ErrorCode code = fresh.status() == SlotStatus.CLOSED ? ErrorCode.SLOT_CLOSED : ErrorCode.SLOT_FULL;
            throw slotUnavailableError(code, hospital, department, fresh, true);
        }
        // 先以“仍为 CONFIRMED 且仍指向原号源”为条件迁移预约单（CAS）：
        // 若同一预约单已被并发改期/取消，则影响行数为 0，抛出异常回滚本次已预占的新号源，不会二次释放原号源
        int moved = appointmentRepository.updateReschedule(appt.id(), newSlot.id(), newSlot.slotDate(),
                newSlot.period(), newSlot.startTime(), newSlot.endTime(), newSlot.doctor(), department.location(),
                appt.slotId(), now);
        if (moved == 0) {
            throw stateChangedError(requireAppointment(appointmentNo), "改期");
        }
        slotRepository.release(appt.slotId(), now);
        eventRepository.insert(appt.id(), "RESCHEDULE", appt.slotId(), newSlot.id(),
                "改期：" + appt.appointmentDate() + " " + appt.startTime() + "-" + appt.endTime() + " -> "
                        + newSlot.slotDate() + " " + newSlot.startTime() + "-" + newSlot.endTime() + " "
                        + newSlot.doctor() + (trimToNull(req.reason()) == null ? "" : "；原因：" + req.reason().trim()),
                now);

        Appointment after = requireAppointment(appointmentNo);
        Slot released = slotQueryService.requireSlot(appt.slotId());
        Slot reserved = slotQueryService.requireSlot(newSlot.id());
        return new RescheduleResult(view(after), slotQueryService.toSlotView(released),
                slotQueryService.toSlotView(reserved));
    }

    // ================================================================== 取消
    /** 取消：预约单状态变为已取消，并立即恢复号源余量。 */
    public ServiceResult<CancelResult> cancel(String appointmentNo, CancelRequest req) {
        LocalDateTime now = LocalDateTime.now(clock);
        String reason = req == null ? null : trimToNull(req.reason());
        CancelResult result = txTemplate.execute(status -> {
            Appointment appt = requireAppointment(appointmentNo);
            requireActive(appt, "取消");
            // 先以“仍为 CONFIRMED 且仍指向原号源”为条件置为 CANCELLED（CAS）；只有迁移成功的事务才释放号源，
            // 避免并发重复取消或与改期并发时把同一号源释放两次
            int cancelled = appointmentRepository.updateCancel(appt.id(), reason, appt.slotId(), now);
            if (cancelled == 0) {
                throw stateChangedError(requireAppointment(appointmentNo), "取消");
            }
            slotRepository.release(appt.slotId(), now);
            eventRepository.insert(appt.id(), "CANCEL", appt.slotId(), null,
                    "取消预约，释放号源 " + appt.slotId() + (reason == null ? "" : "；原因：" + reason), now);
            Appointment after = requireAppointment(appointmentNo);
            Slot released = slotQueryService.requireSlot(appt.slotId());
            return new CancelResult(view(after), slotQueryService.toSlotView(released));
        });
        if (result == null) {
            throw new BusinessException(ErrorCode.INTERNAL_ERROR, "取消办理失败，请稍后重试");
        }
        SlotView slot = result.releasedSlot();
        String message = "取消成功：预约单 " + appointmentNo + " 已取消，号源已释放（" + slot.date() + " "
                + slot.startTime() + "-" + slot.endTime() + " 当前余量 " + slot.remaining() + "）";
        log.info("取消成功：appointmentNo={}，号源 {} 余量恢复为 {}", appointmentNo, slot.slotId(), slot.remaining());
        return new ServiceResult<>(message, result);
    }

    // ================================================================== 查询
    public ServiceResult<AppointmentView> get(String appointmentNo) {
        return new ServiceResult<>("查询成功", view(requireAppointment(appointmentNo)));
    }

    public ServiceResult<AppointmentListResult> list(String userId, String statusText) {
        AppointmentStatus status = null;
        if (statusText != null && !statusText.isBlank()) {
            try {
                status = AppointmentStatus.valueOf(statusText.trim().toUpperCase());
            } catch (IllegalArgumentException ex) {
                throw new BusinessException(ErrorCode.VALIDATION_ERROR,
                        "状态参数只能为 CONFIRMED / CANCELLED / COMPLETED / NO_SHOW",
                        Map.of("field", "status", "value", statusText));
            }
        }
        List<Appointment> list;
        if (userId == null || userId.isBlank()) {
            list = status == null ? appointmentRepository.findAll() : appointmentRepository.findAllByStatus(status);
        } else {
            list = appointmentRepository.findByUser(userId.trim(), status);
        }
        List<AppointmentView> views = list.stream().map(this::view).toList();
        return new ServiceResult<>("共查询到 " + views.size() + " 条预约记录",
                new AppointmentListResult(views, views.size()));
    }

    public ServiceResult<HealthView> health() {
        LocalDate today = slotQueryService.today();
        HealthView view = new HealthView("UP", today, hospitalRepository.count(), departmentRepository.count(),
                slotRepository.count(), appointmentRepository.count(), appointmentRepository.countActive());
        return new ServiceResult<>("服务运行正常", view);
    }

    // ================================================================== 内部工具
    private Appointment requireAppointment(String appointmentNo) {
        return appointmentRepository.findByNo(appointmentNo)
                .orElseThrow(() -> new BusinessException(ErrorCode.APPOINTMENT_NOT_FOUND,
                        "未找到预约单（" + appointmentNo + "），请确认预约单号",
                        Map.of("appointmentNo", appointmentNo)));
    }

    private void requireActive(Appointment appt, String action) {
        if (appt.status() == AppointmentStatus.CANCELLED) {
            throw new BusinessException(ErrorCode.APPOINTMENT_NOT_ACTIVE,
                    "预约单 " + appt.appointmentNo() + " 已取消，无法" + action,
                    dataOf("appointmentNo", appt.appointmentNo(), "status", appt.status().name()));
        }
        if (appt.status() != AppointmentStatus.CONFIRMED) {
            throw new BusinessException(ErrorCode.APPOINTMENT_NOT_ACTIVE,
                    "预约单 " + appt.appointmentNo() + " 当前状态为「" + appt.status().label() + "」，无法" + action,
                    dataOf("appointmentNo", appt.appointmentNo(), "status", appt.status().name()));
        }
    }

    /** 条件更新未命中时的原因判定：已取消/已完成等状态返回 NOT_ACTIVE，仅是号源被并发改期则返回 CONCURRENT_MODIFICATION。 */
    private BusinessException stateChangedError(Appointment fresh, String action) {
        if (fresh.status() != AppointmentStatus.CONFIRMED) {
            return new BusinessException(ErrorCode.APPOINTMENT_NOT_ACTIVE,
                    "预约单 " + fresh.appointmentNo() + " 当前状态为「" + fresh.status().label() + "」，无法" + action,
                    dataOf("appointmentNo", fresh.appointmentNo(), "status", fresh.status().name()));
        }
        return new BusinessException(ErrorCode.CONCURRENT_MODIFICATION,
                "预约单 " + fresh.appointmentNo() + " 已被其他操作更新，本次" + action + "未生效，请刷新预约记录后重试",
                dataOf("appointmentNo", fresh.appointmentNo(), "status", fresh.status().name(), "currentSlotId",
                        fresh.slotId()));
    }

    private BusinessException duplicateError(String patientName, Department department, LocalDate date,
                                             Appointment existing) {
        String message = "就诊人 " + patientName + " 于 " + date + " 在" + department.name() + "已有有效预约（预约单 "
                + existing.appointmentNo() + "，" + existing.startTime() + "-" + existing.endTime() + " "
                + existing.doctor() + "），请勿重复提交；如需调整时间请使用改期";
        return new BusinessException(ErrorCode.DUPLICATE_APPOINTMENT, message,
                dataOf("existingAppointment", view(existing),
                        "duplicateRule", "同一就诊人 + 同一医院 + 同一科室 + 同一日期 仅允许一个有效预约"));
    }

    /** 号源已满 / 已停诊的错误，附带同科室可选日期与时段（alternatives）。 */
    private BusinessException slotUnavailableError(ErrorCode code, Hospital hospital, Department department, Slot slot,
                                                   boolean reschedule) {
        AlternativesView alternatives = slotQueryService.findAlternatives(hospital.id(), department.id(),
                slot.slotDate(), slot.id());
        String when = slot.slotDate() + " " + slot.period().label() + " " + slot.startTime() + "-" + slot.endTime();
        String what = code == ErrorCode.SLOT_CLOSED ? "该时段已停诊" : "号源已约满";
        String message = reschedule
                ? "目标时段 " + when + " " + what + "，无法改期。" + alternatives.summary()
                : when + " " + what + "。" + alternatives.summary();
        return new BusinessException(code, message,
                dataOf("slot", slotQueryService.toSlotView(slot), "alternatives", alternatives));
    }

    private AppointmentView view(Appointment a) {
        List<EventView> history = eventRepository.findByAppointmentId(a.id()).stream()
                .map(e -> new EventView(e.action(), e.createdAt(), e.detail(), e.fromSlotId(), e.toSlotId()))
                .toList();
        return new AppointmentView(a.appointmentNo(), a.userId(), a.patientName(), maskPhone(a.phone()),
                a.hospitalId(), a.hospitalName(), a.departmentId(), a.departmentName(), a.location(), a.slotId(),
                a.appointmentDate().toString(), SlotQueryService.weekday(a.appointmentDate()), a.period().label(),
                a.startTime(), a.endTime(), a.doctor(), a.status().name(), a.status().label(), a.rescheduleCount(),
                a.remark(), a.cancelReason(), a.cancelledAt(), a.createdAt(), a.updatedAt(), history);
    }

    /** 手机号脱敏：138****0001。 */
    public static String maskPhone(String phone) {
        if (phone == null || phone.length() < 7) {
            return phone;
        }
        return phone.substring(0, 3) + "****" + phone.substring(phone.length() - 4);
    }

    private static String trimToNull(String s) {
        if (s == null) {
            return null;
        }
        String t = s.trim();
        return t.isEmpty() ? null : t;
    }

    private static Map<String, Object> dataOf(Object... kv) {
        Map<String, Object> data = new LinkedHashMap<>();
        for (int i = 0; i + 1 < kv.length; i += 2) {
            data.put(String.valueOf(kv[i]), kv[i + 1]);
        }
        return data;
    }

    /** 内部异常：同一确认编号已被并发请求办理，事务回滚后由外层回放首次结果。 */
    private static final class ConfirmReplayException extends RuntimeException {
        private final String confirmId;

        ConfirmReplayException(String confirmId) {
            super("确认编号已被使用：" + confirmId, null, false, false);
            this.confirmId = confirmId;
        }
    }
}
