package com.silvercare.appointment.service;

import java.io.InputStream;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.silvercare.appointment.common.ApiResponse;
import com.silvercare.appointment.common.BusinessException;
import com.silvercare.appointment.common.ErrorCode;
import com.silvercare.appointment.dto.AlternativesView;
import com.silvercare.appointment.dto.AgentInvokeRequest;
import com.silvercare.appointment.dto.AvailableView;
import com.silvercare.appointment.dto.AvailableView.ResolvedPlan;
import com.silvercare.appointment.dto.BookAppointmentRequest;
import com.silvercare.appointment.dto.BookResult;
import com.silvercare.appointment.dto.CancelRequest;
import com.silvercare.appointment.dto.PlanRef;
import com.silvercare.appointment.dto.RescheduleRequest;
import com.silvercare.appointment.dto.ServiceResult;
import com.silvercare.appointment.model.Department;
import com.silvercare.appointment.model.Hospital;
import com.silvercare.appointment.model.Period;
import com.silvercare.appointment.model.Slot;
import com.silvercare.appointment.repository.SlotRepository;

/**
 * 面向智能体的预约接口（工具调度）。
 *
 * <p>与智能体模块的对接契约：
 * <ul>
 *   <li>{@code available(plan)}：按计划（医院、科室、日期，可选时段）查询是否有号；无号时返回
 *       {@code available=false}、{@code reasonCode} 与 {@code alternatives}（可选日期与时段），
 *       属于正常查询结果（success=true）；</li>
 *   <li>{@code book(...)}：提交前复查余量，预约成功才扣减号源；同一 {@code confirmId} 重复提交只办理一次，
 *       返回首次结果（{@code replayed=true}）；</li>
 *   <li>{@code reschedule(...)} / {@code cancel(...)}：改期同步新旧号源余量，取消后恢复号源余量；</li>
 *   <li>失败时抛出 {@link BusinessException}，由接口层转换为 {@code success=false} + 明确错误码与中文原因。</li>
 * </ul>
 */
@Service
public class AgentToolService {

    public static final List<String> TOOL_NAMES = List.of(
            "available", "book", "reschedule", "cancel", "querySlots", "listHospitals", "listDepartments",
            "getAppointment");

    private final SlotQueryService slotQueryService;
    private final AppointmentService appointmentService;
    private final SlotRepository slotRepository;
    private final ObjectMapper objectMapper;
    private final JsonNode toolManifest;

    public AgentToolService(SlotQueryService slotQueryService,
                            AppointmentService appointmentService,
                            SlotRepository slotRepository,
                            ObjectMapper objectMapper) {
        this.slotQueryService = slotQueryService;
        this.appointmentService = appointmentService;
        this.slotRepository = slotRepository;
        this.objectMapper = objectMapper;
        try (InputStream in = new ClassPathResource("agent-tools.json").getInputStream()) {
            this.toolManifest = objectMapper.readTree(in);
        } catch (Exception e) {
            throw new IllegalStateException("加载智能体工具清单 agent-tools.json 失败", e);
        }
    }

    /** 智能体工具清单（OpenAI function calling 格式）。 */
    public JsonNode tools() {
        return toolManifest;
    }

    /** 统一入口：按工具名分发并返回信封。业务失败抛 {@link BusinessException}。 */
    public ApiResponse<Object> call(AgentInvokeRequest request) {
        Map<String, Object> args = request.arguments() == null ? Map.of() : request.arguments();
        String tool = request.tool() == null ? "" : request.tool().trim();
        ServiceResult<?> result = switch (tool) {
            case "available" -> available(parsePlan(args.get("plan")));
            case "book" -> book(
                    parsePlan(args.get("plan")),
                    optionalText(args, "slotId"),
                    requiredText(args, "confirmId"),
                    requiredText(args, "userId"),
                    requiredText(args, "patientName"),
                    requiredText(args, "phone"),
                    optionalText(args, "remark"));
            case "reschedule" -> appointmentService.reschedule(
                    requiredText(args, "appointmentNo"),
                    new RescheduleRequest(requiredText(args, "newSlotId"), optionalText(args, "reason")));
            case "cancel" -> appointmentService.cancel(
                    requiredText(args, "appointmentNo"),
                    new CancelRequest(optionalText(args, "reason")));
            case "querySlots" -> querySlots(args);
            case "listHospitals" -> slotQueryService.listHospitals(flag(args, "includeDepartments", false));
            case "listDepartments" -> slotQueryService.listDepartments(
                    slotQueryService.resolveHospital(requiredText(args, "hospital")).id());
            case "getAppointment" -> appointmentService.get(requiredText(args, "appointmentNo"));
            default -> throw new BusinessException(ErrorCode.TOOL_NOT_FOUND,
                    "未知工具：" + tool + "，可用工具见 GET /api/v1/agent/tools",
                    Map.of("tool", tool, "availableTools", TOOL_NAMES));
        };
        return ApiResponse.ok(result.message(), result.data());
    }

    // ------------------------------------------------------------------ available(plan)
    /**
     * 检查计划对应的号源是否可约。无号时返回 {@code available=false} 及可选日期与时段。
     */
    public ServiceResult<AvailableView> available(PlanRef plan) {
        if (plan == null) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "缺少计划信息 plan");
        }
        Hospital hospital = slotQueryService.resolveHospital(plan.hospital());
        Department department = slotQueryService.resolveDepartment(hospital.id(), plan.department());
        LocalDate date = parseDate(plan.date());
        slotQueryService.checkDateInWindow(date, "查询");
        Period period = Period.fromText(plan.period());

        List<Slot> all = slotRepository.findByQuery(hospital.id(), department.id(), date);
        List<Slot> scoped = all.stream().filter(s -> period == null || s.period() == period).toList();
        List<Slot> available = scoped.stream().filter(Slot::available).toList();
        ResolvedPlan resolved = new ResolvedPlan(hospital.id(), hospital.name(), department.id(), department.name(),
                department.location(), date.toString(), SlotQueryService.weekday(date),
                period == null ? null : period.label());
        List<com.silvercare.appointment.dto.SlotView> slotViews = scoped.stream()
                .map(slotQueryService::toSlotView).toList();
        String periodText = period == null ? "" : period.label();

        if (!available.isEmpty()) {
            Slot recommended = available.get(0);
            String message = date + "（" + SlotQueryService.weekday(date) + "）" + hospital.name() + " "
                    + department.name() + periodText + "有 " + available.size() + " 个可预约时段，推荐 "
                    + recommended.period().label() + " " + recommended.startTime() + "-" + recommended.endTime() + " "
                    + recommended.doctor() + "（余 " + recommended.remaining() + "）";
            return new ServiceResult<>(message,
                    new AvailableView(true, null, resolved, slotViews, recommended.id(), null));
        }

        String reasonCode = scoped.isEmpty() ? ErrorCode.NO_SLOT_FOR_DATE.name() : ErrorCode.SLOT_FULL.name();
        AlternativesView alternatives = slotQueryService.findAlternatives(hospital.id(), department.id(), date, null);
        String message = date + "（" + SlotQueryService.weekday(date) + "）" + department.name() + periodText
                + "没有可预约时段，请换个日期。" + alternatives.summary();
        return new ServiceResult<>(message, new AvailableView(false, reasonCode, resolved, slotViews, null, alternatives));
    }

    // ------------------------------------------------------------------ book(plan, confirmId, ...)
    /**
     * 智能体提交预约：按计划自动选择最早可约时段（或使用指定的 slotId），再调用预约核心服务。
     */
    public ServiceResult<BookResult> book(PlanRef plan, String slotId, String confirmId, String userId,
                                          String patientName, String phone, String remark) {
        if (plan == null) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "缺少计划信息 plan");
        }
        Hospital hospital = slotQueryService.resolveHospital(plan.hospital());
        Department department = slotQueryService.resolveDepartment(hospital.id(), plan.department());
        LocalDate date = parseDate(plan.date());
        Period period = Period.fromText(plan.period());
        slotQueryService.checkDateInWindow(date, "预约");

        String targetSlotId = slotId;
        if (targetSlotId == null || targetSlotId.isBlank()) {
            List<Slot> scoped = slotRepository.findByQuery(hospital.id(), department.id(), date).stream()
                    .filter(s -> period == null || s.period() == period).toList();
            List<Slot> available = scoped.stream().filter(Slot::available).toList();
            if (available.isEmpty()) {
                throw noSlotError(hospital, department, date, period);
            }
            targetSlotId = available.get(0).id();
        } else {
            Slot chosen = slotQueryService.requireSlot(targetSlotId.trim());
            if (!chosen.slotDate().equals(date) || !chosen.hospitalId().equals(hospital.id())
                    || !chosen.departmentId().equals(department.id())) {
                throw new BusinessException(ErrorCode.VALIDATION_ERROR,
                        "slotId 与计划中的医院 / 科室 / 日期不一致，请核对后再提交",
                        Map.of("slotId", chosen.id(), "planDate", date.toString(), "hospitalId", hospital.id(),
                                "departmentId", department.id()));
            }
            targetSlotId = chosen.id();
        }

        BookAppointmentRequest request = new BookAppointmentRequest(userId, patientName, phone, hospital.id(),
                department.id(), targetSlotId, confirmId, remark);
        return appointmentService.book(request);
    }

    private BusinessException noSlotError(Hospital hospital, Department department, LocalDate date, Period period) {
        List<Slot> all = slotRepository.findByQuery(hospital.id(), department.id(), date);
        List<Slot> scoped = all.stream().filter(s -> period == null || s.period() == period).toList();
        ErrorCode code = scoped.isEmpty() ? ErrorCode.NO_SLOT_FOR_DATE : ErrorCode.SLOT_FULL;
        AlternativesView alternatives = slotQueryService.findAlternatives(hospital.id(), department.id(), date, null);
        String periodText = period == null ? "" : period.label();
        String message = date + "（" + SlotQueryService.weekday(date) + "）" + department.name() + periodText
                + "没有可预约时段，请换个日期。" + alternatives.summary();
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("hospitalId", hospital.id());
        data.put("departmentId", department.id());
        data.put("date", date.toString());
        data.put("period", period == null ? null : period.label());
        data.put("alternatives", alternatives);
        return new BusinessException(code, message, data);
    }

    // ------------------------------------------------------------------ querySlots / 参数解析
    private ServiceResult<?> querySlots(Map<String, Object> args) {
        Hospital hospital = slotQueryService.resolveHospital(requiredText(args, "hospital"));
        Department department = slotQueryService.resolveDepartment(hospital.id(), requiredText(args, "department"));
        LocalDate date = parseDate(requiredText(args, "date"));
        return slotQueryService.querySlots(hospital.id(), department.id(), date, optionalText(args, "period"),
                flag(args, "onlyAvailable", false));
    }

    private PlanRef parsePlan(Object raw) {
        if (raw == null) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "缺少必填参数：plan");
        }
        try {
            return objectMapper.convertValue(raw, PlanRef.class);
        } catch (IllegalArgumentException e) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR,
                    "参数 plan 格式不正确，应为 {hospital, department, date, period?, ...} 对象",
                    Map.of("field", "plan"));
        }
    }

    private LocalDate parseDate(String text) {
        if (text == null || text.isBlank()) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "日期不能为空，格式 YYYY-MM-DD",
                    Map.of("field", "date"));
        }
        try {
            return LocalDate.parse(text.trim());
        } catch (DateTimeParseException e) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR,
                    "日期格式应为 YYYY-MM-DD，例如 2026-12-30",
                    Map.of("field", "date", "value", text));
        }
    }

    private static String requiredText(Map<String, Object> args, String key) {
        Object v = args.get(key);
        if (v == null || String.valueOf(v).isBlank()) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "缺少必填参数：" + key, Map.of("field", key));
        }
        return String.valueOf(v).trim();
    }

    private static String optionalText(Map<String, Object> args, String key) {
        Object v = args.get(key);
        if (v == null) {
            return null;
        }
        String s = String.valueOf(v).trim();
        return s.isEmpty() ? null : s;
    }

    private static boolean flag(Map<String, Object> args, String key, boolean defaultValue) {
        Object v = args.get(key);
        if (v == null) {
            return defaultValue;
        }
        if (v instanceof Boolean b) {
            return b;
        }
        return Boolean.parseBoolean(String.valueOf(v));
    }
}
