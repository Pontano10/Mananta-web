package es.mananta.tesoreria.api;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/** Lo que tendría la remesa si se generara ahora. */
public record VistaPreviaRemesa(LocalDate fechaCobro, LocalDate hasta, List<AdeudoRemesa> adeudos,
        List<ExclusionRemesa> excluidos, int recibos, BigDecimal total) {
}
