package es.mananta.acceso;

import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

interface UsuarioRepository extends JpaRepository<Usuario, UUID> {

    Optional<Usuario> findBySub(String sub);

    /**
     * Crea el usuario o actualiza su correo, nombre y último acceso en una sola sentencia: dos logins
     * simultáneos de una persona nueva no chocan con la restricción única de {@code sub}.
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(nativeQuery = true, value = """
            INSERT INTO usuario (id, sub, email, nombre)
            VALUES (:id, :sub, :email, :nombre)
            ON CONFLICT (sub) DO UPDATE
               SET email = EXCLUDED.email, nombre = EXCLUDED.nombre, ultimo_acceso = now()
            """)
    void registrarAcceso(
            @Param("id") UUID id,
            @Param("sub") String sub,
            @Param("email") String email,
            @Param("nombre") String nombre);
}
