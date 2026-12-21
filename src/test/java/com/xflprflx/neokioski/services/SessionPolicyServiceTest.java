package com.xflprflx.neokioski.services;

import com.xflprflx.neokioski.models.SystemSetting;
import com.xflprflx.neokioski.models.User;
import com.xflprflx.neokioski.models.access.AccessAudit;
import com.xflprflx.neokioski.repositories.AccessAuditRepository;
import com.xflprflx.neokioski.repositories.SystemSettingRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@DisplayName("Unit Test: SessionPolicyService — tempo sem uso até encerrar a sessão")
class SessionPolicyServiceTest {

    @Mock private SystemSettingRepository settingRepository;
    @Mock private AccessAuditRepository auditRepository;
    @Mock private AccessService accessService;

    private SessionPolicyService service;

    @BeforeEach
    void setUp() {
        service = new SessionPolicyService(settingRepository, auditRepository, accessService);
    }

    @Test
    @DisplayName("Sem configuração no banco, usa o padrão de 8 horas")
    void missingSetting_usesDefault() {
        // Given
        when(settingRepository.findById(SessionPolicyService.IDLE_TIMEOUT_KEY)).thenReturn(Optional.empty());
        // When / Then
        assertEquals(480, service.getIdleTimeoutMinutes());
    }

    @Test
    @DisplayName("Valor inválido no banco (texto ou fora do intervalo) cai no padrão")
    void invalidSetting_usesDefault() {
        // Given: alguém gravou um valor abaixo do mínimo direto no banco
        when(settingRepository.findById(SessionPolicyService.IDLE_TIMEOUT_KEY))
                .thenReturn(Optional.of(new SystemSetting(SessionPolicyService.IDLE_TIMEOUT_KEY, "5")));
        // When / Then
        assertEquals(480, service.getIdleTimeoutMinutes());
    }

    @Test
    @DisplayName("O valor é guardado em memória: consultas seguidas não vão ao banco a cada requisição")
    void value_isCached() {
        // Given
        when(settingRepository.findById(SessionPolicyService.IDLE_TIMEOUT_KEY))
                .thenReturn(Optional.of(new SystemSetting(SessionPolicyService.IDLE_TIMEOUT_KEY, "120")));
        // When
        int first = service.getIdleTimeoutMinutes();
        int second = service.getIdleTimeoutMinutes();
        // Then
        assertEquals(120, first);
        assertEquals(120, second);
        verify(settingRepository, times(1)).findById(any());
    }

    @Test
    @DisplayName("Alterar grava o valor, quem alterou, a auditoria e passa a valer na hora")
    void update_savesAuditsAndRefreshesCache() {
        // Given: o valor atual é 8 h e o admin está logado
        User admin = new User();
        admin.setId(1L);
        admin.setUsername("chefe");
        when(accessService.currentUser()).thenReturn(Optional.of(admin));
        when(settingRepository.findById(SessionPolicyService.IDLE_TIMEOUT_KEY))
                .thenReturn(Optional.of(new SystemSetting(SessionPolicyService.IDLE_TIMEOUT_KEY, "480")));

        // When: muda para 4 h 30 min
        service.updateIdleTimeoutMinutes(270);

        // Then
        ArgumentCaptor<SystemSetting> saved = ArgumentCaptor.forClass(SystemSetting.class);
        verify(settingRepository).save(saved.capture());
        assertEquals("270", saved.getValue().getValue());
        assertEquals("chefe", saved.getValue().getUpdatedBy());
        assertNotNull(saved.getValue().getUpdatedAt());
        ArgumentCaptor<AccessAudit> audit = ArgumentCaptor.forClass(AccessAudit.class);
        verify(auditRepository).save(audit.capture());
        assertEquals("SESSION_POLICY_UPDATED", audit.getValue().getAction());
        assertEquals("Encerrar após 4 h 30 min sem uso (antes: 8 h)", audit.getValue().getDetails());
        assertEquals(270, service.getIdleTimeoutMinutes());
    }

    @Test
    @DisplayName("Valores fora de 30 min a 24 h são recusados sem gravar nada")
    void update_outOfRange_isRejected() {
        // When / Then
        assertThrows(AccessRuleException.class, () -> service.updateIdleTimeoutMinutes(29));
        assertThrows(AccessRuleException.class, () -> service.updateIdleTimeoutMinutes(24 * 60 + 1));
        verify(settingRepository, never()).save(any());
        verify(auditRepository, never()).save(any());
    }

    @Test
    @DisplayName("Formatação legível dos minutos")
    void format_readable() {
        assertEquals("30 min", SessionPolicyService.format(30));
        assertEquals("8 h", SessionPolicyService.format(480));
        assertEquals("1 h 30 min", SessionPolicyService.format(90));
    }
}
