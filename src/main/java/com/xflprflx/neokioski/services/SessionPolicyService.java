package com.xflprflx.neokioski.services;

import com.xflprflx.neokioski.models.SystemSetting;
import com.xflprflx.neokioski.models.User;
import com.xflprflx.neokioski.models.access.AccessAudit;
import com.xflprflx.neokioski.repositories.AccessAuditRepository;
import com.xflprflx.neokioski.repositories.SystemSettingRepository;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Optional;

/**
 * Política de permanência logado: por quanto tempo sem uso real (mouse, teclado, toque, rolagem ou abertura de página)
 * a sessão do usuário continua válida. O valor fica no banco ({@code tb_system_settings}) e é editado pelo administrador
 * na tela Controle de Acesso &gt; Sessão. Quem aplica a regra é o {@code IdleSessionFilter}.
 */
@Service
public class SessionPolicyService {

    public static final String IDLE_TIMEOUT_KEY = "session.idle-timeout-minutes";
    public static final int DEFAULT_IDLE_MINUTES = 8 * 60;
    public static final int MIN_IDLE_MINUTES = 30;
    public static final int MAX_IDLE_MINUTES = 24 * 60;

    /** O filtro consulta o valor a cada requisição: guarda em memória e relê do banco no máximo a cada minutx. */
    private static final long CACHE_MILLIS = 60_000;

    private final SystemSettingRepository settingRepository;
    private final AccessAuditRepository auditRepository;
    private final AccessService accessService;

    private volatile Integer cachedMinutes;
    private volatile long cachedAt;

    public SessionPolicyService(SystemSettingRepository settingRepository, AccessAuditRepository auditRepository,
                                AccessService accessService) {
        this.settingRepository = settingRepository;
        this.auditRepository = auditRepository;
        this.accessService = accessService;
    }

    /**
     * Tempo sem uso real, em minutos, após o qual a sessão é encerrada. Usa o valor em memória por até 1 minutx; se a
     * configuração não existir ou for inválida, usa o padrão de 8 horas.
     * @return Minutos de inatividade permitidos.
     */
    @Transactional(readOnly = true)
    public int getIdleTimeoutMinutes() {
        Integer cached = cachedMinutes;
        if (cached != null && System.currentTimeMillis() - cachedAt < CACHE_MILLIS) {
            return cached;
        }
        int minutes = settingRepository.findById(IDLE_TIMEOUT_KEY)
                .map(SystemSetting::getValue)
                .flatMap(SessionPolicyService::parseMinutes)
                .orElse(DEFAULT_IDLE_MINUTES);
        cachedMinutes = minutes;
        cachedAt = System.currentTimeMillis();
        return minutes;
    }

    /**
     * Configuração atual completa (para a tela mostrar quem alterou e quando).
     * @return A configuração, se existir no banco.
     */
    @Transactional(readOnly = true)
    @PreAuthorize("@accessService.canRead('ACCESS_CONTROL')")
    public Optional<SystemSetting> getIdleTimeoutSetting() {
        return settingRepository.findById(IDLE_TIMEOUT_KEY);
    }

    /**
     * Altera o tempo sem uso real até a sessão ser encerrada. Vale para todos os usuários, inclusive sessões já abertas,
     * em até 1 minutx. Registra a alteração na auditoria do Controle de Acesso.
     * @param minutes Novo tempo, entre 30 minutos e 24 horas.
     * @throws AccessRuleException se o valor estiver fora do intervalo.
     */
    @Transactional
    @PreAuthorize("@accessService.canWrite('ACCESS_CONTROL')")
    public void updateIdleTimeoutMinutes(int minutes) {
        if (minutes < MIN_IDLE_MINUTES || minutes > MAX_IDLE_MINUTES) {
            throw new AccessRuleException("O tempo sem uso deve ficar entre " + format(MIN_IDLE_MINUTES) + " e "
                    + format(MAX_IDLE_MINUTES) + ".");
        }
        User actor = accessService.currentUser()
                .orElseThrow(() -> new AccessRuleException("Usuário não autenticado."));
        SystemSetting setting = settingRepository.findById(IDLE_TIMEOUT_KEY)
                .orElseGet(() -> new SystemSetting(IDLE_TIMEOUT_KEY, String.valueOf(DEFAULT_IDLE_MINUTES)));
        int previous = parseMinutes(setting.getValue()).orElse(DEFAULT_IDLE_MINUTES);
        setting.setValue(String.valueOf(minutes));
        setting.setUpdatedAt(Instant.now());
        setting.setUpdatedBy(actor.getUsername());
        settingRepository.save(setting);
        auditRepository.save(new AccessAudit(actor.getId(), actor.getUsername(), "SESSION_POLICY_UPDATED",
                "Sessão", "Encerrar após " + format(minutes) + " sem uso (antes: " + format(previous) + ")"));
        cachedMinutes = minutes;
        cachedAt = System.currentTimeMillis();
    }

    /**
     * Formata minutos para leitura, por exemplo "8 h", "1 h 30 min" ou "45 min".
     * @param minutes Quantidade de minutos.
     * @return Texto legível.
     */
    public static String format(int minutes) {
        int h = minutes / 60;
        int m = minutes % 60;
        if (h == 0) return m + " min";
        return m == 0 ? h + " h" : h + " h " + m + " min";
    }

    private static Optional<Integer> parseMinutes(String value) {
        try {
            int minutes = Integer.parseInt(value.trim());
            return minutes >= MIN_IDLE_MINUTES && minutes <= MAX_IDLE_MINUTES ? Optional.of(minutes) : Optional.empty();
        } catch (RuntimeException e) {
            return Optional.empty();
        }
    }
}
