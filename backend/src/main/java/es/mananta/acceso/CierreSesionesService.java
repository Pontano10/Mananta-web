package es.mananta.acceso;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Map;
import java.util.Objects;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.session.FindByIndexNameSessionRepository;
import org.springframework.session.Session;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Cierra las sesiones de Mananta de una persona cuando auth-server lo avisa (Back-Channel Logout). */
@Service
public class CierreSesionesService {

    private final FindByIndexNameSessionRepository<? extends Session> sesiones;
    private final JdbcClient jdbc;

    CierreSesionesService(FindByIndexNameSessionRepository<? extends Session> sesiones, JdbcClient jdbc) {
        this.sesiones = sesiones;
        this.jdbc = jdbc;
    }

    /**
     * Anota el {@code jti} como usado. Devuelve {@code false} si ya se había usado (repetición del mismo
     * token). Aprovecha para borrar los ya caducados.
     */
    @Transactional
    public boolean anotarUso(String emisor, String jti, Instant caduca) {
        jdbc.sql("DELETE FROM logout_token_usado WHERE caduca < now() - interval '5 minutes'").update();
        int insertadas = jdbc.sql("""
                INSERT INTO logout_token_usado (emisor, jti, caduca) VALUES (:emisor, :jti, :caduca)
                ON CONFLICT (emisor, jti) DO NOTHING
                """)
                .param("emisor", emisor)
                .param("jti", jti)
                .param("caduca", Timestamp.from(caduca))
                .update();
        return insertadas == 1;
    }

    /**
     * Cierra las sesiones de {@code sub}; si llega {@code sid}, solo la de esa sesión de auth-server.
     * Devuelve cuántas se cerraron (0 si ya estaban cerradas: no es un error).
     */
    public int cerrar(String sub, String sid) {
        Map<String, ? extends Session> deLaPersona = sesiones.findByPrincipalName(sub);
        int cerradas = 0;
        for (Session sesion : deLaPersona.values()) {
            if (sid == null || Objects.equals(sid, sidDe(sesion))) {
                sesiones.deleteById(sesion.getId());
                cerradas++;
            }
        }
        return cerradas;
    }

    private static String sidDe(Session sesion) {
        Object contexto = sesion.getAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY);
        if (contexto instanceof SecurityContext seguridad
                && seguridad.getAuthentication() != null
                && seguridad.getAuthentication().getPrincipal() instanceof OidcUser usuario) {
            return usuario.getIdToken().getClaimAsString("sid");
        }
        return null;
    }
}
