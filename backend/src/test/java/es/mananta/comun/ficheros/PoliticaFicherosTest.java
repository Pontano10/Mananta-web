package es.mananta.comun.ficheros;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Set;

import org.junit.jupiter.api.Test;
import org.springframework.util.unit.DataSize;

class PoliticaFicherosTest {

    @Test
    void elModuloFormaParteDeLaClaveYSoloAdmiteMinusculasNumerosYGuiones() {
        assertThat(new PoliticaFicheros("tablon", DataSize.ofMegabytes(1), TipoFichero.IMAGENES).modulo())
                .isEqualTo("tablon");
        for (String malo : new String[] {"Tablon", "../otro", "a/b", "", "1modulo"}) {
            assertThatThrownBy(() -> new PoliticaFicheros(malo, DataSize.ofMegabytes(1), TipoFichero.IMAGENES))
                    .as(malo).isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Test
    void exigeTamanoPositivoYAlMenosUnTipo() {
        assertThatThrownBy(() -> new PoliticaFicheros("tablon", DataSize.ofBytes(0), TipoFichero.IMAGENES))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new PoliticaFicheros("tablon", DataSize.ofMegabytes(1), Set.of()))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
