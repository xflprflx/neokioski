package com.xflprflx.neokioski.utils;

import com.xflprflx.neokioski.models.User;
import com.xflprflx.neokioski.models.access.AccessProfile;

import java.util.Collection;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * Conversão dos perfis que devem ouvir um alerta para o formato gravado na mensagem de chat
 * (ids de perfil separados por vírgula, ex.: {@code "2,1"}) e a checagem inversa no cliente.
 * Lista vazia significa "todos".
 */
public final class AlertProfileUtils {

    private AlertProfileUtils() {
    }

    public static String toCsv(Collection<AccessProfile> profiles) {
        if (profiles == null) {
            return null;
        }
        return profiles.stream()
                .filter(Objects::nonNull)
                .map(AccessProfile::getId)
                .filter(Objects::nonNull)
                .sorted()
                .map(String::valueOf)
                .collect(Collectors.joining(","));
    }

    /** Verdadeiro se o alerta é para todos (sem filtro) ou se o perfil do usuário está entre os alvos. */
    public static boolean isTargeted(String csv, User user) {
        if (csv == null || csv.isBlank()) {
            return true;
        }
        if (user == null || user.getProfile() == null || user.getProfile().getId() == null) {
            return false;
        }
        String mine = String.valueOf(user.getProfile().getId());
        for (String token : csv.split(",")) {
            if (mine.equals(token.trim())) {
                return true;
            }
        }
        return false;
    }
}
