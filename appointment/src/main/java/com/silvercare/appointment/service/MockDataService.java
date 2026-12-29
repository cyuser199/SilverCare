package com.silvercare.appointment.service;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.silvercare.appointment.dto.ListResults.ResetResult;
import com.silvercare.appointment.dto.ServiceResult;
import com.silvercare.appointment.model.Department;
import com.silvercare.appointment.model.Hospital;
import com.silvercare.appointment.model.Period;
import com.silvercare.appointment.model.Slot;
import com.silvercare.appointment.model.SlotStatus;
import com.silvercare.appointment.repository.AppointmentEventRepository;
import com.silvercare.appointment.repository.AppointmentRepository;
import com.silvercare.appointment.repository.DepartmentRepository;
import com.silvercare.appointment.repository.HospitalRepository;
import com.silvercare.appointment.repository.SequenceRepository;
import com.silvercare.appointment.repository.SlotRepository;
import com.silvercare.appointment.service.SeedDataLoader.SeedDepartment;
import com.silvercare.appointment.service.SeedDataLoader.SeedFile;
import com.silvercare.appointment.service.SeedDataLoader.SeedHospital;
import com.silvercare.appointment.service.SeedDataLoader.SeedSlotTemplate;

/**
 * 模拟数据维护：按种子模板重建医院、科室与号源（restart / demo / 测试前调用）。
 */
@Service
public class MockDataService {

    public static final String SEQ_APPOINTMENT_NO = "appointment_no";
    private static final Logger log = LoggerFactory.getLogger(MockDataService.class);
    private static final DateTimeFormatter YYYYMMDD = DateTimeFormatter.ofPattern("yyyyMMdd");

    private final SeedDataLoader seedLoader;
    private final HospitalRepository hospitalRepository;
    private final DepartmentRepository departmentRepository;
    private final SlotRepository slotRepository;
    private final AppointmentRepository appointmentRepository;
    private final AppointmentEventRepository eventRepository;
    private final SequenceRepository sequenceRepository;
    private final Clock clock;
    private final TransactionTemplate txTemplate;

    public MockDataService(SeedDataLoader seedLoader,
                           HospitalRepository hospitalRepository,
                           DepartmentRepository departmentRepository,
                           SlotRepository slotRepository,
                           AppointmentRepository appointmentRepository,
                           AppointmentEventRepository eventRepository,
                           SequenceRepository sequenceRepository,
                           Clock clock,
                           PlatformTransactionManager transactionManager) {
        this.seedLoader = seedLoader;
        this.hospitalRepository = hospitalRepository;
        this.departmentRepository = departmentRepository;
        this.slotRepository = slotRepository;
        this.appointmentRepository = appointmentRepository;
        this.eventRepository = eventRepository;
        this.sequenceRepository = sequenceRepository;
        this.clock = clock;
        this.txTemplate = new TransactionTemplate(transactionManager);
    }

    /** 当天（北京时间）。 */
    public LocalDate today() {
        return LocalDate.now(clock);
    }

    /** 若号源表为空（首次启动），按当天自动写入模拟数据。 */
    public void resetIfEmpty() {
        if (slotRepository.count() == 0) {
            reset(today());
        }
    }

    /**
     * 按指定基准日重建全部模拟数据：清空预约单与操作轨迹，号源模板按 dayOffset 物化为具体日期。
     */
    public ServiceResult<ResetResult> reset(LocalDate baseDate) {
        LocalDate target = baseDate == null ? today() : baseDate;
        ResetResult result = txTemplate.execute(status -> doReset(target));
        log.info("模拟数据已重置，基准日期 {}，号源时段 {} 个", target, result == null ? 0 : result.slotCount());
        return new ServiceResult<>(
                "模拟数据已重置，基准日期 " + target + "，共 " + (result == null ? 0 : result.slotCount()) + " 个号源时段",
                result);
    }

    private ResetResult doReset(LocalDate baseDate) {
        LocalDateTime now = LocalDateTime.now(clock);
        eventRepository.deleteAll();
        appointmentRepository.deleteAll();
        slotRepository.deleteAll();
        departmentRepository.deleteAll();
        hospitalRepository.deleteAll();
        sequenceRepository.save(SEQ_APPOINTMENT_NO, 0L);

        SeedFile seed = seedLoader.seed();
        for (SeedHospital h : seed.hospitals()) {
            hospitalRepository.insert(new Hospital(h.id(), h.name(), h.alias(), h.level(), h.address(), h.phone(),
                    h.intro(), now, now), now);
        }
        for (SeedDepartment d : seed.departments()) {
            departmentRepository.insert(new Department(d.id(), d.hospitalId(), d.name(), d.alias(), d.location(),
                    d.description(), now, now), now);
        }

        Map<String, Integer> counters = new HashMap<>();
        int slotCount = 0;
        for (SeedSlotTemplate t : seed.slotTemplates()) {
            LocalDate date = baseDate.plusDays(t.dayOffset());
            String dateKey = date.format(YYYYMMDD);
            String counterKey = t.departmentId() + "|" + dateKey;
            int seq = counters.merge(counterKey, 1, Integer::sum);
            String slotId = String.format("%s-%s-%02d", t.departmentId(), dateKey, seq);
            Slot slot = new Slot(slotId, t.hospitalId(), t.departmentId(), date, Period.fromText(t.period()),
                    LocalTime.parse(t.startTime()), LocalTime.parse(t.endTime()), t.doctor(), t.capacity(),
                    t.booked(), SlotStatus.valueOf(t.status() == null ? "OPEN" : t.status()), now, now);
            slotRepository.insert(slot, now);
            slotCount++;
        }
        return new ResetResult(baseDate, slotCount, 0);
    }
}
