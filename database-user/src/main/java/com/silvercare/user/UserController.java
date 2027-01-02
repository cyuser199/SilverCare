package com.silvercare.user;

import java.io.IOException;
import java.util.*;
import jakarta.servlet.*;
import jakarta.servlet.http.*;
import jakarta.validation.Valid;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.*;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.stereotype.Component;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.util.WebUtils;
import static com.silvercare.user.Models.*;

@RestController
@RequestMapping("/api/v1")
class UserController {
    private final UserService service;
    UserController(UserService service) { this.service=service; }
    private String owner(HttpSession session) { return service.owner((String)session.getAttribute("owner")); }

    @PostMapping("/session") Profile login(@Valid @RequestBody Login body,HttpServletRequest req) {
        var old=req.getSession(false);
        if(old!=null) old.invalidate();
        service.login(body);
        req.getSession(true).setAttribute("owner",body.account());
        return service.profile(body.account());
    }
    @DeleteMapping("/session") @ResponseStatus(HttpStatus.NO_CONTENT)
    void logout(HttpServletRequest req) {
        var session=req.getSession(false);
        if(session!=null) session.invalidate();
    }
    @GetMapping("/me") Profile profile(HttpSession s) { return service.profile(owner(s)); }
    @PutMapping("/me") Profile change(HttpSession s,@Valid @RequestBody ProfileInput body) {
        return service.save(owner(s),body);
    }
    @GetMapping("/family") List<Member> list(HttpSession s) { return service.list(owner(s)); }
    @GetMapping("/family/{id}") Member get(HttpSession s,@PathVariable long id) { return service.get(owner(s),id); }
    @PostMapping("/family") @ResponseStatus(HttpStatus.CREATED)
    Member add(HttpSession s,@Valid @RequestBody MemberInput body) { return service.add(owner(s),body); }
    @PutMapping("/family/{id}") Member edit(HttpSession s,@PathVariable long id,@Valid @RequestBody MemberInput body) {
        return service.edit(owner(s),id,body);
    }
    @PutMapping("/family/{id}/permission") Member grant(HttpSession s,@PathVariable long id,@Valid @RequestBody Grant body) {
        return service.grant(owner(s),id,body);
    }
    @DeleteMapping("/family/{id}") @ResponseStatus(HttpStatus.NO_CONTENT)
    void remove(HttpSession s,@PathVariable long id,@RequestParam long version) { service.remove(owner(s),id,version); }
    @PostMapping("/family/{id}/preview") Preview preview(HttpSession s,@PathVariable long id) {
        synchronized (WebUtils.getSessionMutex(s)) {
            String uid=owner(s);
            // 同一会话的预览、取消和确认必须按顺序执行。
            s.removeAttribute("pending");
            var pending=service.preview(uid,id);
            s.setAttribute("pending",pending);
            return pending.preview();
        }
    }
    @DeleteMapping("/preview") @ResponseStatus(HttpStatus.NO_CONTENT)
    void cancel(HttpSession s) {
        synchronized (WebUtils.getSessionMutex(s)) {
            owner(s); s.removeAttribute("pending");
        }
    }
    @PostMapping("/confirm") Map<String,String> confirm(HttpSession s,@Valid @RequestBody Confirmation input) {
        synchronized (WebUtils.getSessionMutex(s)) {
            String uid=owner(s);
            Pending p=(Pending)s.getAttribute("pending");
            if(p==null || !p.preview().token().equals(input.token())) throw UserService.expired();
            s.removeAttribute("pending");
            service.confirm(uid,p);
            return Map.of("message","模拟通知已完成，未发送真实短信。");
        }
    }
    @ExceptionHandler(ResponseStatusException.class)
    ResponseEntity<?> business(ResponseStatusException ex) {
        return ResponseEntity.status(ex.getStatusCode()).body(Map.of("message",Objects.requireNonNullElse(ex.getReason(),"操作失败。")));
    }
    @ExceptionHandler({MethodArgumentNotValidException.class,HttpMessageNotReadableException.class})
    ResponseEntity<?> invalid() { return ResponseEntity.badRequest().body(Map.of("message","请检查姓名、手机号、关系和提交字段。")); }
    @ExceptionHandler(DataIntegrityViolationException.class)
    ResponseEntity<?> conflict() {
        return ResponseEntity.status(409).body(Map.of("message","资料重复或不符合约束，请核对手机号和办理记录。"));
    }
}

@Component
class BrowserGuard extends OncePerRequestFilter {
    @Override protected void doFilterInternal(HttpServletRequest req,HttpServletResponse res,FilterChain chain)
            throws IOException,ServletException {
        res.setHeader("Cache-Control","no-store");
        res.setHeader("Content-Security-Policy","default-src 'self'; frame-ancestors 'none'; base-uri 'none'; form-action 'self'");
        res.setHeader("X-Content-Type-Options","nosniff");
        // 不启用 CORS。跨站表单不能添加该自定义头，跨源脚本的预检也不能通过。
        if(!Set.of("GET","HEAD").contains(req.getMethod()) && (!"1".equals(req.getHeader("X-SilverCare"))
                || "cross-site".equals(req.getHeader("Sec-Fetch-Site")))) {
            res.sendError(403); return;
        }
        chain.doFilter(req,res);
    }
}
