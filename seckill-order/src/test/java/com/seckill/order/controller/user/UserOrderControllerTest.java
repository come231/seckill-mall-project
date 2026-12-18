package com.seckill.order.controller.user;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.seckill.common.exception.ServiceException;
import com.seckill.common.util.JwtUtil;
import com.seckill.order.ratelimit.UserQpsLimiter;
import com.seckill.order.service.OrderService;
import java.util.HashMap;
import java.util.Map;
import javax.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class UserOrderControllerTest {

    @Mock
    private OrderService orderService;
    @Mock
    private UserQpsLimiter userQpsLimiter;
    @InjectMocks
    private UserOrderController controller;

    @Test
    void seckillRequestIsRejectedBeforeBusinessWhenUserRateLimitIsExceeded() {
        HttpServletRequest request = org.mockito.Mockito.mock(HttpServletRequest.class);
        Map<String, Object> claims = new HashMap<>();
        claims.put("userId", 7L);
        when(request.getHeader("Authorization"))
            .thenReturn("Bearer " + JwtUtil.generateAccessToken(claims));
        when(userQpsLimiter.allowRequest(7L)).thenReturn(false);

        assertThrows(ServiceException.class, () -> controller.create(request, 1L, 1));

        verify(orderService, never()).createSeckillOrder(7L, 1L, 1);
    }
}
