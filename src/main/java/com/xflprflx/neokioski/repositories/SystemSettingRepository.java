package com.xflprflx.neokioski.repositories;

import com.xflprflx.neokioski.models.SystemSetting;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Acesso às configurações gerais do sistema (tabela chave/valor {@code tb_system_settings}).
 */
public interface SystemSettingRepository extends JpaRepository<SystemSetting, String> {
}
