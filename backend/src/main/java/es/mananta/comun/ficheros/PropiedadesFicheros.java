package es.mananta.comun.ficheros;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.util.unit.DataSize;

/**
 * Configuración del almacenamiento de ficheros. Llega por variables de entorno ({@code MANANTA_S3_*}).
 *
 * @param tamanoMaximo     límite global por fichero; ninguna {@link PoliticaFicheros} lo supera
 * @param vidaMaximaUrl    vida máxima de una dirección firmada de descarga directa
 * @param s3               conexión con el almacenamiento compatible con S3
 */
@ConfigurationProperties("mananta.ficheros")
public record PropiedadesFicheros(
        @DefaultValue("25MB") DataSize tamanoMaximo,
        @DefaultValue("PT5M") Duration vidaMaximaUrl,
        @DefaultValue S3 s3) {

    /**
     * @param endpoint   dirección del servicio S3; vacía en AWS (se usa la de la región)
     * @param region     región de S3 (SeaweedFS acepta cualquiera)
     * @param bucket     bucket privado de Mananta
     * @param accessKey  clave de acceso; vacía en AWS para usar el rol de la instancia
     * @param secretKey  secreto de la clave de acceso; nunca se registra
     * @param pathStyle  direcciones {@code endpoint/bucket/clave}, necesarias en SeaweedFS
     */
    public record S3(
            String endpoint,
            @DefaultValue("eu-south-2") String region,
            @DefaultValue("mananta") String bucket,
            String accessKey,
            String secretKey,
            @DefaultValue("true") boolean pathStyle) {

        @Override
        public String toString() {
            return "S3[endpoint=" + endpoint + ", region=" + region + ", bucket=" + bucket
                    + ", accessKey=" + accessKey + ", secretKey=***, pathStyle=" + pathStyle + "]";
        }
    }
}
