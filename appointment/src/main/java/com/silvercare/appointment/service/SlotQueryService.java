package com.silvercare.appointment.service;

import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Service;

import com.silvercare.appointment.common.BusinessException;
import com.silvercare.appointment.common.ErrorCode;
import com.silvercare.appointment.dto.AlternativesView;
import com.silvercare.appointment.dto.AlternativesView.AltDateView;
import com.silvercare.appointment.dto.AlternativesView.AltSlotView;
import com.silvercare.appointment.dto.DepartmentView;
import com.silvercare.appointment.dto.HospitalView;
import com.silvercare.appointment.dto.ListResults.DepartmentListResult;
import com.silvercare.appointment.dto.ListResults.HospitalListResult;
import com.silvercare.appointment.dto.ServiceResult;
import com.silvercare.appointment.dto.SlotQueryView;
import com.silvercare.appointment.dto.SlotView;
import com.silvercare.appointment.model.Department;
import com.silvercare.appointment.model.Hospital;
import com.silvercare.appointment.model.Period;
import com.silvercare.appointment.model.Slot;
import com.silvercare.appointment.repository.DepartmentRepository;
import com.silvercare.appointment.repository.HospitalRepository;
import com.silvercare.appointment.repository.SlotRepository;

/**
 * 号源与机构查询服务：医院 / 科室 / 号源时段查询、名称解析、无号时的可选日期与时段推荐。
 */
@Service
public class SlotQueryService {

    /** 可预约窗口：今天起 14 天（含今天）。 */
    public static final int BOOKING_WINDOW_DAYS = 14;
    /** 无号时优先向后查找的连续天数。 */
    public static final int ALTERNATIVE_SEARCH_DAYS = 7;
    public static final int MAX_ALTERNATIVE_DATES = 5;
    public static final int MAX_ALTERNATIVE_SLOTS = 4;

    private static final String[] WEEKDAYS = {"周一", "周二", "周三", "周四", "周五", "周六", "周日"};

    private final HospitalRepository hospitalRepository;
    private final DepartmentRepository departmentRepository;
    private final SlotRepository slotRepository;
    private final Clock clock;

    public SlotQueryService(HospitalRepository hospitalRepository,
                            DepartmentRepository departmentRepository,
                            SlotRepository slotRepository,
                            Clock clock) {
        this.hospitalRepository = hospitalRepository;
        this.departmentRepository = departmentRepository;
        this.slotRepository = slotRepository;
        this.clock = clock;
    }

    // ------------------------------------------------------------------ 日期工具
    public LocalDate today() {
        return LocalDate.now(clock);
    }

    public LocalDate maxBookingDate() {
        return today().plusDays(BOOKING_WINDOW_DAYS - 1L);
    }

    /** 中文星期：周一…周日。 */
    public static String weekday(LocalDate date) {
        return WEEKDAYS[date.getDayOfWeek().getValue() - 1];
    }

    /** 校验日期在可预约窗口（今天 ~ 今天+13 天）内，否则抛出 DATE_OUT_OF_RANGE。 */
    public void checkDateInWindow(LocalDate date, String scene) {
        LocalDate today = today();
        if (date.isBefore(today)) {
            throw new BusinessException(ErrorCode.DATE_OUT_OF_RANGE,
                    scene + "日期 " + date + " 早于今天（" + today + "），无法" + scene,
                    windowData());
        }
        LocalDate max = maxBookingDate();
        if (date.isAfter(max)) {
            throw new BusinessException(ErrorCode.DATE_OUT_OF_RANGE,
                    "仅支持" + scene + "今天起 " + BOOKING_WINDOW_DAYS + " 天内的号源（最晚 " + max + "）",
                    windowData());
        }
    }

    public Map<String, Object> windowData() {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("today", today().toString());
        data.put("minDate", today().toString());
        data.put("maxDate", maxBookingDate().toString());
        return data;
    }

    // ------------------------------------------------------------------ 存在性 / 解析
    public Hospital requireHospital(String hospitalId) {
        return hospitalRepository.findById(hospitalId)
                .orElseThrow(() -> new BusinessException(ErrorCode.HOSPITAL_NOT_FOUND,
                        "未找到医院（" + hospitalId + "），请确认医院编号",
                        Map.of("hospitalId", hospitalId, "availableHospitals", hospitalBriefs())));
    }

    public Department requireDepartment(String departmentId, String hospitalId) {
        Department dept = departmentRepository.findById(departmentId)
                .orElseThrow(() -> new BusinessException(ErrorCode.DEPARTMENT_NOT_FOUND,
                        "未找到科室（" + departmentId + "），请确认科室编号",
                        Map.of("departmentId", departmentId)));
        if (!dept.hospitalId().equals(hospitalId)) {
            Hospital hospital = hospitalRepository.findById(hospitalId).orElse(null);
            throw new BusinessException(ErrorCode.DEPARTMENT_HOSPITAL_MISMATCH,
                    "科室「" + dept.name() + "」不属于" + (hospital == null ? "所选医院" : "「" + hospital.name() + "」")
                            + "，请重新选择科室",
                    Map.of("departmentId", departmentId, "departmentHospitalId", dept.hospitalId(),
                            "hospitalId", hospitalId));
        }
        return dept;
    }

    public Slot requireSlot(String slotId) {
        return slotRepository.findById(slotId)
                .orElseThrow(() -> new BusinessException(ErrorCode.SLOT_NOT_FOUND,
                        "未找到号源时段（" + slotId + "），可能已下线，请重新查询可预约时段",
                        Map.of("slotId", slotId)));
    }

    /**
     * 把医院名称 / 别名 / 编号解析为医院实体（供智能体 available(plan)、book 等使用）。
     */
    public Hospital resolveHospital(String nameOrId) {
        if (nameOrId == null || nameOrId.isBlank()) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "医院不能为空");
        }
        String key = nameOrId.trim();
        Hospital best = null;
        int bestScore = 0;
        for (Hospital h : hospitalRepository.findAll()) {
            int score = matchScore(key, h.id(), h.name(), h.alias());
            if (score > bestScore) {
                bestScore = score;
                best = h;
            }
        }
        if (best == null) {
            throw new BusinessException(ErrorCode.HOSPITAL_NOT_FOUND,
                    "没有找到医院「" + key + "」，可选的医院有：" + hospitalNames(),
                    Map.of("hospital", key, "availableHospitals", hospitalBriefs()));
        }
        return best;
    }

    /**
     * 把科室名称 / 别名 / 编号解析为某医院下的科室实体。
     */
    public Department resolveDepartment(String hospitalId, String nameOrId) {
        if (nameOrId == null || nameOrId.isBlank()) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "科室不能为空");
        }
        String key = nameOrId.trim();
        List<Department> departments = departmentRepository.findByHospitalId(hospitalId);
        Department best = null;
        int bestScore = 0;
        for (Department d : departments) {
            int score = matchScore(key, d.id(), d.name(), d.alias());
            if (score > bestScore) {
                bestScore = score;
                best = d;
            }
        }
        if (best == null) {
            Hospital hospital = requireHospital(hospitalId);
            throw new BusinessException(ErrorCode.DEPARTMENT_NOT_FOUND,
                    "「" + hospital.name() + "」没有找到科室「" + key + "」，该院科室有：" + departmentNames(departments),
                    Map.of("department", key, "hospitalId", hospitalId, "departments", departmentBriefs(departments)));
        }
        return best;
    }

    /** 名称匹配打分：编号精确 > 名称精确 > 别名精确 > 名称包含 > 别名包含。 */
    private int matchScore(String key, String id, String name, String alias) {
        if (id.equalsIgnoreCase(key)) {
            return 100;
        }
        if (name.equals(key)) {
            return 90;
        }
        List<String> aliases = splitAlias(alias);
        for (String a : aliases) {
            if (a.equals(key)) {
                return 85;
            }
        }
        if (name.contains(key)) {
            return 70;
        }
        for (String a : aliases) {
            if (a.contains(key) || key.contains(a)) {
                return 60;
            }
        }
        return 0;
    }

    private List<String> splitAlias(String alias) {
        if (alias == null || alias.isBlank()) {
            return List.of();
        }
        return List.of(alias.split("[,，]"));
    }

    // ------------------------------------------------------------------ 视图转换
    public SlotView toSlotView(Slot s) {
        Hospital h = hospitalRepository.findById(s.hospitalId()).orElse(null);
        Department d = departmentRepository.findById(s.departmentId()).orElse(null);
        return new SlotView(s.id(), s.hospitalId(), h == null ? "" : h.name(), s.departmentId(),
                d == null ? "" : d.name(), d == null ? "" : d.location(), s.slotDate().toString(),
                weekday(s.slotDate()), s.period().label(), s.startTime(), s.endTime(), s.doctor(), s.capacity(),
                s.booked(), s.remaining(), s.availability());
    }

    public AltSlotView toAltSlot(Slot s) {
        return new AltSlotView(s.id(), s.slotDate().toString(), weekday(s.slotDate()), s.period().label(),
                s.startTime(), s.endTime(), s.doctor(), s.remaining());
    }

    private AltDateView toAltDate(LocalDate date, List<Slot> slots) {
        List<AltSlotView> views = slots.stream().limit(MAX_ALTERNATIVE_SLOTS).map(this::toAltSlot).toList();
        int totalRemaining = slots.stream().mapToInt(Slot::remaining).sum();
        return new AltDateView(date.toString(), weekday(date), slots.size(), totalRemaining, views);
    }

    // ------------------------------------------------------------------ 无号推荐
    /**
     * 构造无号时的可选日期与时段：
     * <ol>
     *   <li>{@code sameDateSlots}：目标日期当天仍有余量的其他时段；</li>
     *   <li>{@code otherDates}：目标日期之后 7 天内有余量的日期及具体时段；</li>
     *   <li>若之后 7 天均无号，则回退为可预约窗口内其余有号日期（{@code searchMode=window_fallback}）。</li>
     * </ol>
     */
    public AlternativesView findAlternatives(String hospitalId, String departmentId, LocalDate targetDate,
                                            String excludeSlotId) {
        List<Slot> sameDate = slotRepository.findAvailableBetween(hospitalId, departmentId, targetDate, targetDate,
                excludeSlotId);
        List<AltDateView> otherDates = new ArrayList<>();
        LocalDate windowEnd = maxBookingDate();
        for (int offset = 1; offset <= ALTERNATIVE_SEARCH_DAYS; offset++) {
            LocalDate d = targetDate.plusDays(offset);
            if (d.isBefore(today()) || d.isAfter(windowEnd)) {
                continue;
            }
            List<Slot> avail = slotRepository.findAvailableBetween(hospitalId, departmentId, d, d, excludeSlotId);
            if (!avail.isEmpty()) {
                otherDates.add(toAltDate(d, avail));
            }
        }
        boolean fallback = false;
        if (otherDates.isEmpty()) {
            LocalDate d = today();
            while (!d.isAfter(windowEnd) && otherDates.size() < MAX_ALTERNATIVE_DATES) {
                if (!d.equals(targetDate)) {
                    List<Slot> avail = slotRepository.findAvailableBetween(hospitalId, departmentId, d, d, excludeSlotId);
                    if (!avail.isEmpty()) {
                        otherDates.add(toAltDate(d, avail));
                    }
                }
                d = d.plusDays(1);
            }
            otherDates.sort(Comparator.comparing(AltDateView::date));
            fallback = !otherDates.isEmpty();
        }
        if (otherDates.size() > MAX_ALTERNATIVE_DATES) {
            otherDates = new ArrayList<>(otherDates.subList(0, MAX_ALTERNATIVE_DATES));
        }

        List<AltSlotView> sameDateViews = sameDate.stream().limit(MAX_ALTERNATIVE_SLOTS).map(this::toAltSlot).toList();
        String summary;
        if (!otherDates.isEmpty()) {
            AltDateView first = otherDates.get(0);
            summary = targetDate + " 暂无可预约号源；最近可选：" + first.date() + "（" + first.weekday() + "）共 "
                    + first.slotCount() + " 个时段，最早 " + first.slots().get(0).startTime() + "-"
                    + first.slots().get(0).endTime();
            if (otherDates.size() > 1) {
                summary += "，另有 " + (otherDates.size() - 1) + " 个日期可选";
            }
        } else if (!sameDateViews.isEmpty()) {
            summary = targetDate + " 该时段无号，但当天仍有其他时段可约";
        } else {
            summary = "可预约窗口内（" + today() + " 至 " + windowEnd + "）该科室暂无余号，请更换科室或稍后再试";
        }
        return new AlternativesView(sameDateViews, otherDates, summary, fallback ? "window_fallback" : "forward_7_days");
    }

    // ------------------------------------------------------------------ 对外查询
    public ServiceResult<HospitalListResult> listHospitals(boolean includeDepartments) {
        List<Hospital> hospitals = hospitalRepository.findAll();
        List<Department> departments = departmentRepository.findAll();
        List<HospitalView> views = new ArrayList<>();
        for (Hospital h : hospitals) {
            List<HospitalView.DepartmentBrief> briefs = departments.stream()
                    .filter(d -> d.hospitalId().equals(h.id()))
                    .map(d -> new HospitalView.DepartmentBrief(d.id(), d.name(), d.location()))
                    .toList();
            views.add(new HospitalView(h.id(), h.name(), h.alias(), h.level(), h.address(), h.phone(), h.intro(),
                    briefs.size(), includeDepartments ? briefs : null));
        }
        return new ServiceResult<>("共查询到 " + views.size() + " 家医院",
                new HospitalListResult(views, views.size(), today()));
    }

    public ServiceResult<DepartmentListResult> listDepartments(String hospitalId) {
        Hospital hospital = requireHospital(hospitalId);
        List<Department> departments = departmentRepository.findByHospitalId(hospitalId);
        LocalDate today = today();
        LocalDate windowEnd = maxBookingDate();
        List<DepartmentView> views = new ArrayList<>();
        for (Department d : departments) {
            LocalDate next = slotRepository.findNextAvailableDate(hospitalId, d.id(), today, windowEnd);
            views.add(new DepartmentView(d.id(), d.hospitalId(), d.name(), d.alias(), d.location(), d.description(),
                    next));
        }
        return new ServiceResult<>(hospital.name() + "共 " + views.size() + " 个科室",
                new DepartmentListResult(new SlotQueryView.HospitalBrief(hospital.id(), hospital.name(), hospital.level()),
                        views, views.size()));
    }

    public ServiceResult<SlotView> getSlot(String slotId) {
        Slot slot = requireSlot(slotId);
        return new ServiceResult<>("查询成功", toSlotView(slot));
    }

    /**
     * 按医院、科室、日期查询号源时段；可选按时段（上午 / 下午）筛选、仅返回有余量的时段。
     * 指定日期无号时，{@code alternatives} 给出可选日期与时段。
     */
    public ServiceResult<SlotQueryView> querySlots(String hospitalId, String departmentId, LocalDate date,
                                                   String periodText, boolean onlyAvailable) {
        Hospital hospital = requireHospital(hospitalId);
        Department department = requireDepartment(departmentId, hospitalId);
        checkDateInWindow(date, "查询");
        Period period = Period.fromText(periodText);

        List<Slot> all = slotRepository.findByQuery(hospitalId, departmentId, date);
        List<Slot> scoped = all.stream().filter(s -> period == null || s.period() == period).toList();
        List<Slot> available = scoped.stream().filter(Slot::available).toList();
        boolean hasAvailable = !available.isEmpty();
        List<Slot> listed = onlyAvailable ? available : scoped;

        List<SlotView> slotViews = listed.stream().map(this::toSlotView).toList();
        int totalRemaining = available.stream().mapToInt(Slot::remaining).sum();
        AlternativesView alternatives = hasAvailable ? null
                : findAlternatives(hospitalId, departmentId, date, null);

        SlotQueryView view = new SlotQueryView(
                new SlotQueryView.HospitalBrief(hospital.id(), hospital.name(), hospital.level()),
                new SlotQueryView.DepartmentBrief(department.id(), department.name(), department.location()),
                date.toString(), weekday(date), period == null ? null : period.label(), slotViews, scoped.size(),
                available.size(), totalRemaining, hasAvailable, alternatives);

        String message;
        if (hasAvailable) {
            message = date + "（" + weekday(date) + "）" + department.name() + "共 " + available.size()
                    + " 个时段可预约，余号 " + totalRemaining + " 个";
        } else {
            String reason = all.isEmpty() ? "该日期该科室没有排班" : "该日期号源已约满";
            message = date + "（" + weekday(date) + "）" + reason + "。" + alternatives.summary();
        }
        return new ServiceResult<>(message, view);
    }

    // ------------------------------------------------------------------ 内部展示辅助
    private List<Map<String, Object>> hospitalBriefs() {
        return hospitalRepository.findAll().stream()
                .map(h -> {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("hospitalId", h.id());
                    m.put("name", h.name());
                    return m;
                })
                .toList();
    }

    private List<Map<String, Object>> departmentBriefs(List<Department> departments) {
        return departments.stream()
                .map(d -> {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("departmentId", d.id());
                    m.put("name", d.name());
                    return m;
                })
                .toList();
    }

    private String hospitalNames() {
        return hospitalRepository.findAll().stream().map(Hospital::name).reduce((a, b) -> a + "、" + b).orElse("");
    }

    private String departmentNames(List<Department> departments) {
        return departments.stream().map(Department::name).reduce((a, b) -> a + "、" + b).orElse("");
    }
}
