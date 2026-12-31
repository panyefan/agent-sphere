package com.buukle.agent.instance.service.impl;

import com.buukle.agent.admin.dtvo.vo.SysRoleVO;
import com.buukle.agent.admin.spi.RoleSpi;
import com.buukle.agent.admin.spi.TenantScopeSpi;
import com.buukle.agent.common.context.TenantScope;
import com.buukle.agent.instance.dtvo.enums.UserEnum;
import com.buukle.agent.instance.dtvo.vo.AuthIntrospectVO;
import com.buukle.agent.instance.dtvo.vo.UserVO;
import com.buukle.agent.instance.spi.UserSpi;
import com.buukle.agent.instance.spi.UserTokenSpi;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** Introspection claims must carry the token expiry contracted by relying services. */
@ExtendWith(MockitoExtension.class)
class AuthIntrospectServiceImplTest {

    private static final String TOKEN = "opaque-token";

    @Mock
    private UserTokenSpi userTokenSpi;
    @Mock
    private UserSpi userSpi;
    @Mock
    private TenantScopeSpi tenantScopeSpi;
    @Mock
    private RoleSpi roleSpi;
    @InjectMocks
    private AuthIntrospectServiceImpl service;

    private void stubActiveUser(LocalDateTime expiry) {
        when(userTokenSpi.validate(TOKEN)).thenReturn(7L);
        UserVO user = new UserVO();
        user.setUsername("admin");
        user.setStatus(UserEnum.STATUS_ACTIVE);
        when(userSpi.getByUserId(7L)).thenReturn(user);
        TenantScope scope = mock(TenantScope.class);
        when(scope.currentTenantId()).thenReturn(1L);
        when(tenantScopeSpi.resolve(7L, "admin")).thenReturn(scope);
        when(tenantScopeSpi.isTenantActive(1L)).thenReturn(true);
        SysRoleVO role = new SysRoleVO();
        role.setCode("USER");
        when(roleSpi.listByUserId(7L, 1L)).thenReturn(List.of(role));
        when(userTokenSpi.expiresAt(TOKEN)).thenReturn(expiry);
    }

    @Test
    void activeClaimsCarryTokenExpiryAsIsoInstant() {
        LocalDateTime expiry = LocalDateTime.now().plusDays(30);
        stubActiveUser(expiry);
        AuthIntrospectVO vo = service.introspect(TOKEN);
        assertTrue(vo.isActive());
        assertEquals(
                expiry.atZone(ZoneId.systemDefault()).toInstant().toString(),
                vo.getExpiresAt());
    }

    @Test
    void invalidTokenIsInactiveWithoutExpiry() {
        when(userTokenSpi.validate(TOKEN)).thenReturn(null);
        AuthIntrospectVO vo = service.introspect(TOKEN);
        assertFalse(vo.isActive());
        assertNull(vo.getExpiresAt());
        verifyNoInteractions(userSpi, tenantScopeSpi, roleSpi);
    }

    @Test
    void disabledTenantIsInactiveButExpiryStillReported() {
        LocalDateTime expiry = LocalDateTime.now().plusDays(30);
        stubActiveUser(expiry);
        when(tenantScopeSpi.isTenantActive(1L)).thenReturn(false);
        AuthIntrospectVO vo = service.introspect(TOKEN);
        assertFalse(vo.isActive());
        assertEquals("DISABLED", vo.getTenantStatus());
        assertEquals(
                expiry.atZone(ZoneId.systemDefault()).toInstant().toString(),
                vo.getExpiresAt());
    }

    @Test
    void missingExpiryLeavesClaimNull() {
        stubActiveUser(null);
        AuthIntrospectVO vo = service.introspect(TOKEN);
        assertTrue(vo.isActive());
        assertNull(vo.getExpiresAt());
    }
}