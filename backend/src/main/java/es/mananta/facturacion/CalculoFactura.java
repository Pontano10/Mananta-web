package es.mananta.facturacion;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

import es.mananta.facturacion.api.FacturaDetalle.Desglose;
import es.mananta.facturacion.api.FacturaDetalle.Linea;
import es.mananta.facturacion.api.TratamientoIva;

/** Totales de una factura (S43): el IVA se calcula una vez por tipo, sobre la suma de sus bases. */
record CalculoFactura(List<Desglose> desglose, BigDecimal base, BigDecimal cuota) {

    private static final BigDecimal CERO = new BigDecimal("0.00");
    private static final BigDecimal CIEN = new BigDecimal("100");

    static CalculoFactura de(List<Linea> lineas) {
        Map<TratamientoIva, BigDecimal> bases = new EnumMap<>(TratamientoIva.class);
        lineas.forEach(l -> bases.merge(l.tratamiento(), l.base().setScale(2), BigDecimal::add));
        List<Desglose> desglose = bases.entrySet().stream()
                .map(e -> new Desglose(e.getKey(), e.getValue(), cuota(e.getKey(), e.getValue()))).toList();
        return new CalculoFactura(desglose, desglose.stream().map(Desglose::base).reduce(CERO, BigDecimal::add),
                desglose.stream().map(Desglose::cuota).reduce(CERO, BigDecimal::add));
    }

    BigDecimal total() {
        return base.add(cuota);
    }

    private static BigDecimal cuota(TratamientoIva t, BigDecimal base) {
        return t.exenta() ? CERO : base.multiply(t.tipo()).divide(CIEN, 2, RoundingMode.HALF_UP);
    }
}
