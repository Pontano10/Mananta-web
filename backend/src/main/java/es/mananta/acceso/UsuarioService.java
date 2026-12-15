package es.mananta.acceso;

import java.util.Optional;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import es.mananta.acceso.api.ContactoUsuario;

/** Usuarios de Mananta vinculados a una cuenta de auth-server por {@code sub}. */
@Service
public class UsuarioService {

    private static final int MAX_NOMBRE = 200;
    private static final int MAX_EMAIL = 320;

    private final UsuarioRepository usuarios;

    UsuarioService(UsuarioRepository usuarios) {
        this.usuarios = usuarios;
    }

    /** Alta en el primer login o actualización en los siguientes. Devuelve el usuario tal como queda. */
    @Transactional
    public Usuario registrarAcceso(String sub, String email, String nombre) {
        usuarios.registrarAcceso(UUID.randomUUID(), sub, recortar(email, MAX_EMAIL), recortar(nombre, MAX_NOMBRE));
        return usuarios.findBySub(sub).orElseThrow();
    }

    @Transactional(readOnly = true)
    public Optional<Usuario> buscarPorSub(String sub) {
        return usuarios.findBySub(sub);
    }

    @Transactional(readOnly = true)
    public Optional<Usuario> buscar(UUID id) {
        return usuarios.findById(id);
    }

    /** Nombre y correo de una persona, para que otros módulos le escriban sin ver la entidad {@link Usuario}. */
    @Transactional(readOnly = true)
    public Optional<ContactoUsuario> contacto(UUID id) {
        return usuarios.findById(id).map(u -> new ContactoUsuario(u.getNombre(), u.getEmail()));
    }

    private static String recortar(String valor, int maximo) {
        if (valor == null || valor.isBlank()) {
            return null;
        }
        String limpio = valor.strip();
        return limpio.length() <= maximo ? limpio : limpio.substring(0, maximo);
    }
}
