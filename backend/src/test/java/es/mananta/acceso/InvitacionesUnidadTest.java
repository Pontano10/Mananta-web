package es.mananta.acceso;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;

import org.junit.jupiter.api.Test;

/** Piezas sin base de datos de las invitaciones y el webhook (S09). */
class InvitacionesUnidadTest {

    @Test
    void elCorreoSeComparaSinEspaciosYEnMinusculas() {
        assertThat(InvitacionService.normalizar("  Ana.Perez@Example.TEST ")).isEqualTo("ana.perez@example.test");
    }

    @Test
    void laEsperaEntreReintentosCreceHastaUnaHora() {
        assertThat(EnvioInvitaciones.espera(1, null)).isEqualTo(Duration.ofSeconds(30));
        assertThat(EnvioInvitaciones.espera(2, null)).isEqualTo(Duration.ofMinutes(1));
        assertThat(EnvioInvitaciones.espera(4, null)).isEqualTo(Duration.ofMinutes(4));
        assertThat(EnvioInvitaciones.espera(9, null)).isEqualTo(Duration.ofHours(1));
        assertThat(EnvioInvitaciones.espera(60, null)).isEqualTo(Duration.ofHours(1));
    }

    @Test
    void nuncaSeEsperaMenosDeLoQuePideAuthServer() {
        assertThat(EnvioInvitaciones.espera(1, Duration.ofMinutes(10))).isEqualTo(Duration.ofMinutes(10));
        assertThat(EnvioInvitaciones.espera(4, Duration.ofSeconds(5))).isEqualTo(Duration.ofMinutes(4));
    }

    @Test
    void elRetryAfterSeLeeEnSegundosYSeAcota() {
        assertThat(ClienteMaquinaAuth.reintentarTras("120")).isEqualTo(Duration.ofSeconds(120));
        assertThat(ClienteMaquinaAuth.reintentarTras("999999")).isEqualTo(Duration.ofHours(1));
        assertThat(ClienteMaquinaAuth.reintentarTras(null)).isNull();
        assertThat(ClienteMaquinaAuth.reintentarTras("mañana")).isNull();
        assertThat(ClienteMaquinaAuth.reintentarTras("-5")).isNull();
    }

    @Test
    void soloLosFallosPasajerosSeReintentan() {
        assertThat(new ErrorAuthServer(429, "too_many_requests", null).reintentable()).isTrue();
        assertThat(new ErrorAuthServer(502, "mail_not_sent", null).reintentable()).isTrue();
        assertThat(new ErrorAuthServer(0, "sin_conexion", null).reintentable()).isTrue();
        assertThat(new ErrorAuthServer(409, "username_in_use", null).reintentable()).isFalse();
        assertThat(new ErrorAuthServer(422, "invalid_role", null).reintentable()).isFalse();
    }

    @Test
    void cadaBloqueoSeOrdenaPorSuAmbitoYLosTiposSinEfectoNoTienenClave() {
        assertThat(EventosAuth.clave(new EventosAuth.Evento("1", "user.blocked", "s", 1, "app"))).isEqualTo("bloqueo_app");
        assertThat(EventosAuth.clave(new EventosAuth.Evento("1", "user.unblocked", "s", 1, null)))
                .isEqualTo("bloqueo_account");
        assertThat(EventosAuth.clave(new EventosAuth.Evento("1", "user.deleted", "s", 1, null))).isEqualTo("borrado");
        assertThat(EventosAuth.clave(new EventosAuth.Evento("1", "user.email_verified", "s", 1, null))).isNull();
    }
}
