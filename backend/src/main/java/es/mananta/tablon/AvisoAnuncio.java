package es.mananta.tablon;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import es.mananta.acceso.MembresiaService;
import es.mananta.acceso.api.PersonaConPerfil;
import es.mananta.censo.ContactosCensoService;
import es.mananta.censo.api.ContactoHermano;
import es.mananta.comun.correo.CorreoNuevo;
import es.mananta.comun.correo.ServicioCorreo;
import es.mananta.comun.html.SaneadorHtml;
import es.mananta.tablon.api.AlcanceAnuncio;
import es.mananta.tablon.api.DestinoAnuncio;

/**
 * A quién llega un anuncio y su aviso por correo (S21). Los perfiles se resuelven en el momento: personas
 * con membresía activa en ese perfil. El correo de cada persona es el de su ficha activa y, si no tiene
 * ficha o correo en ella, el de su cuenta. Cada dirección recibe un solo correo.
 */
@Component
class AvisoAnuncio {

    static final int MAX_TEXTO = 1000;

    private final ContactosCensoService censo;
    private final MembresiaService membresias;
    private final ServicioCorreo correo;
    private final String urlPublica;

    AvisoAnuncio(ContactosCensoService censo, MembresiaService membresias, ServicioCorreo correo,
            @Value("${mananta.url-publica:}") String urlPublica) {
        this.censo = censo;
        this.membresias = membresias;
        this.correo = correo;
        this.urlPublica = urlPublica == null ? "" : urlPublica.strip().replaceAll("/+$", "");
    }

    /** Personas que lo verán y correos distintos que saldrían con el aviso. */
    AlcanceAnuncio alcance(DestinoAnuncio destino, List<UUID> perfiles, List<UUID> hermanos) {
        if (destino == DestinoAnuncio.TODOS) {
            return new AlcanceAnuncio(censo.contarActivos(), direcciones(destino, perfiles, hermanos).size());
        }
        List<PersonaConPerfil> personas = membresias.personasConPerfiles(perfiles);
        Set<UUID> fichas = censo.activos(hermanos);
        Set<Object> distintas = new java.util.HashSet<>(fichas);
        for (PersonaConPerfil persona : personas) {
            distintas.add(persona.hermanoId() != null ? persona.hermanoId() : persona.usuarioId());
        }
        return new AlcanceAnuncio(distintas.size(), direcciones(destino, perfiles, hermanos).size());
    }

    /** Encola un correo por dirección distinta y devuelve cuántos. */
    int avisar(Anuncio anuncio, List<UUID> perfiles, List<UUID> hermanos) {
        Map<String, String> destinatarios = direcciones(anuncio.getDestino(), perfiles, hermanos);
        String asunto = correo.texto("anuncio.asunto", anuncio.getTitulo());
        String texto = SaneadorHtml.extracto(anuncio.getCuerpoHtml(), MAX_TEXTO);
        String enlace = urlPublica.isEmpty() ? "" : urlPublica + "/portal/tablon/" + anuncio.getId();
        destinatarios.forEach((email, nombre) -> {
            Map<String, Object> variables = new HashMap<>();
            variables.put("nombrePersona", nombre == null ? "" : nombre);
            variables.put("titulo", anuncio.getTitulo());
            variables.put("texto", texto);
            variables.put("enlace", enlace);
            correo.encolar(new CorreoNuevo(email, asunto, "anuncio", variables));
        });
        return destinatarios.size();
    }

    /** Dirección (en minúsculas) → nombre, sin repetir y solo direcciones que el correo acepta. */
    private Map<String, String> direcciones(DestinoAnuncio destino, List<UUID> perfiles, List<UUID> hermanos) {
        Map<String, String> resultado = new LinkedHashMap<>();
        if (destino == DestinoAnuncio.TODOS) {
            censo.activosConCorreo().forEach(c -> anadir(resultado, c.email(), c.nombre()));
            return resultado;
        }
        censo.contactosActivos(hermanos).forEach(c -> anadir(resultado, c.email(), c.nombre()));
        List<PersonaConPerfil> personas = membresias.personasConPerfiles(perfiles);
        Map<UUID, ContactoHermano> fichas = censo.contactosActivos(personas.stream().map(PersonaConPerfil::hermanoId)
                .filter(java.util.Objects::nonNull).collect(Collectors.toSet())).stream()
                .collect(Collectors.toMap(ContactoHermano::id, c -> c));
        for (PersonaConPerfil persona : personas) {
            ContactoHermano ficha = persona.hermanoId() == null ? null : fichas.get(persona.hermanoId());
            if (ficha != null && ficha.email() != null) {
                anadir(resultado, ficha.email(), ficha.nombre());
            } else {
                anadir(resultado, persona.email(), persona.nombre());
            }
        }
        return resultado;
    }

    private static void anadir(Map<String, String> resultado, String email, String nombre) {
        if (email == null) {
            return;
        }
        String limpio = email.strip().toLowerCase(Locale.ROOT);
        if (ServicioCorreo.direccionValida(limpio)) {
            resultado.putIfAbsent(limpio, nombre);
        }
    }
}
