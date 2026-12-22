package es.mananta.tesoreria;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import es.mananta.comun.multientidad.ContextoEntidad;

/**
 * Apuntes de los donativos en el libro (S41). Donativos no toca las tablas de Tesorería: pide aquí el ingreso al
 * registrar un donativo dinerario y su rectificación al anularlo. Va siempre dentro de la transacción de quien llama.
 */
@Service
public class DonativosLibroService {

    private final LibroService libro;

    DonativosLibroService(LibroService libro) {
        this.libro = libro;
    }

    /** Ingreso del donativo en la cuenta de efectivo o de banco. {@code 409 ejercicio_cerrado}, {@code 422 cuenta_no_valida}. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void apuntar(UUID donativoId, LocalDate fecha, boolean efectivo, BigDecimal importe, String donante) {
        libro.apuntarDonativo(ContextoEntidad.entidadActivaObligatoria(), donativoId, fecha, efectivo, importe, donante);
    }

    /** Rectifica hoy el ingreso de un donativo anulado (si lo tenía). {@code 409 ejercicio_cerrado}. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void rectificar(UUID donativoId, String donante, String motivo) {
        libro.rectificarDonativo(ContextoEntidad.entidadActivaObligatoria(), donativoId, EjerciciosContablesService.hoy(),
                donante, motivo);
    }

    /** Hoy en Madrid, como lo ve el libro. */
    public LocalDate hoy() {
        return EjerciciosContablesService.hoy();
    }
}
