package com.silvercare.coordination;

import static com.silvercare.coordination.CoordinationModels.*;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import jakarta.servlet.http.HttpSession;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/coordination")
public class CoordinationController {
    private final CoordinationService service;

    public CoordinationController(CoordinationService service) {
        this.service = service;
    }

    @GetMapping("/demo")
    public Map<String, Object> demo() {
        return Map.of("environment", "模拟环境", "timeZone", "Asia/Shanghai", "seedDay", service.seedDay());
    }

    @GetMapping("/schedule")
    public List<Event> schedule(@RequestParam LocalDate day) {
        return service.conflict(day);
    }

    @PostMapping("/preview")
    public Reply preview(@RequestBody Plan plan, HttpSession session,
                         @CookieValue(name = UserFamilyClient.SESSION_COOKIE, required = false) String userSession) {
        return service.preview(plan, session, userSession);
    }

    @PostMapping("/confirm")
    public Reply confirm(@RequestBody Confirm request, HttpSession session,
                         @CookieValue(name = UserFamilyClient.SESSION_COOKIE, required = false) String userSession) {
        return service.confirm(request.token(), session, userSession);
    }

    @PostMapping("/result")
    public Reply result(@RequestBody Confirm request, HttpSession session,
                         @CookieValue(name = UserFamilyClient.SESSION_COOKIE, required = false) String userSession) {
        return service.result(request.token(), session, userSession);
    }

    @PostMapping("/notification/retry")
    public Reply retry(@RequestBody Confirm request, HttpSession session,
                         @CookieValue(name = UserFamilyClient.SESSION_COOKIE, required = false) String userSession) {
        return service.retryNotification(request.token(), session, userSession);
    }
}
