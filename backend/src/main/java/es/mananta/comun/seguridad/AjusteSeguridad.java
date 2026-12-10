package es.mananta.comun.seguridad;

import org.springframework.security.config.annotation.web.builders.HttpSecurity;

/**
 * Ajuste de la cadena de seguridad que aporta un módulo (p. ej. {@code acceso} con el login de
 * auth-server). Así {@code comun} monta la cadena sin depender de ningún módulo de dominio.
 *
 * <p>Se aplica antes de la regla final «todo lo demás exige sesión»: un ajuste puede abrir rutas
 * concretas con {@code permitAll()}, pero nunca declarar {@code anyRequest()}.
 */
@FunctionalInterface
public interface AjusteSeguridad {

    void aplicar(HttpSecurity http) throws Exception;
}
