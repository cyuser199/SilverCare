package com.silvercare.user;

import java.util.UUID;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.web.server.ResponseStatusException;
import static com.silvercare.user.Models.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class UserControllerConcurrencyTest {
    private static final String OWNER = "u_demo_001";
    private static Pending pending() {
        return new Pending(OWNER, 1, 0, 1,
            new Preview(UUID.randomUUID().toString(), "家属", "模拟通知", false), System.currentTimeMillis()+300000);
    }

    @Test void previewAndConfirmCannotUseOldTokenConcurrently() throws Exception {
        var service=mock(UserService.class);
        var controller=new UserController(service);
        var session=new MockHttpSession();
        session.setAttribute("owner",OWNER);
        var old=pending(); var fresh=pending();
        session.setAttribute("pending",old);
        when(service.owner(OWNER)).thenReturn(OWNER);
        var entered=new CountDownLatch(1); var release=new CountDownLatch(1);
        when(service.preview(OWNER,1)).thenAnswer(invocation -> {
            entered.countDown();
            if (!release.await(5,TimeUnit.SECONDS)) throw new AssertionError("preview was not released");
            return fresh;
        });
        var executor=Executors.newFixedThreadPool(2);
        try {
            var preview=executor.submit(() -> controller.preview(session,1));
            assertTrue(entered.await(5,TimeUnit.SECONDS));
            var started=new CountDownLatch(1);
            var confirm=executor.submit(() -> {
                started.countDown();
                return controller.confirm(session,new Confirmation(old.preview().token()));
            });
            assertTrue(started.await(5,TimeUnit.SECONDS));
            assertThrows(TimeoutException.class,() -> confirm.get(200,TimeUnit.MILLISECONDS));
            release.countDown();
            assertEquals(fresh.preview(),preview.get(5,TimeUnit.SECONDS));
            var failure=assertThrows(ExecutionException.class,() -> confirm.get(5,TimeUnit.SECONDS));
            assertInstanceOf(ResponseStatusException.class,failure.getCause());
            assertEquals(409,((ResponseStatusException)failure.getCause()).getStatusCode().value());
            verify(service,never()).confirm(anyString(),any());
            assertSame(fresh,session.getAttribute("pending"));
        } finally { release.countDown(); executor.shutdownNow(); }
    }

    @Test void concurrentConfirmationConsumesTokenOnce() throws Exception {
        var service=mock(UserService.class);
        var controller=new UserController(service);
        var session=new MockHttpSession();
        session.setAttribute("owner",OWNER);
        var item=pending(); session.setAttribute("pending",item);
        when(service.owner(OWNER)).thenReturn(OWNER);
        var entered=new CountDownLatch(1); var release=new CountDownLatch(1);
        doAnswer(invocation -> {
            entered.countDown();
            if (!release.await(5,TimeUnit.SECONDS)) throw new AssertionError("confirm was not released");
            return null;
        }).when(service).confirm(OWNER,item);
        var executor=Executors.newFixedThreadPool(2);
        try {
            var first=executor.submit(() -> controller.confirm(session,new Confirmation(item.preview().token())));
            assertTrue(entered.await(5,TimeUnit.SECONDS));
            var started=new CountDownLatch(1);
            var second=executor.submit(() -> {
                started.countDown();
                return controller.confirm(session,new Confirmation(item.preview().token()));
            });
            assertTrue(started.await(5,TimeUnit.SECONDS));
            assertThrows(TimeoutException.class,() -> second.get(200,TimeUnit.MILLISECONDS));
            release.countDown();
            assertNotNull(first.get(5,TimeUnit.SECONDS));
            var failure=assertThrows(ExecutionException.class,() -> second.get(5,TimeUnit.SECONDS));
            assertInstanceOf(ResponseStatusException.class,failure.getCause());
            assertEquals(409,((ResponseStatusException)failure.getCause()).getStatusCode().value());
            verify(service,times(1)).confirm(OWNER,item);
        } finally { release.countDown(); executor.shutdownNow(); }
    }
}
