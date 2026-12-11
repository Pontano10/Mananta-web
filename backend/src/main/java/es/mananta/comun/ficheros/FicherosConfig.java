package es.mananta.comun.ficheros;

import java.net.URI;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.util.StringUtils;

import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.AwsCredentialsProvider;
import software.amazon.awssdk.auth.credentials.DefaultCredentialsProvider;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.core.checksums.RequestChecksumCalculation;
import software.amazon.awssdk.core.checksums.ResponseChecksumValidation;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.S3Configuration;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;

/**
 * Cliente S3 y {@link Almacen}. Con {@code endpoint} (SeaweedFS) se usan la dirección y las claves
 * indicadas; sin él (AWS) se usan la región y las credenciales del entorno (rol de la tarea ECS).
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(PropiedadesFicheros.class)
class FicherosConfig {

    @Bean(destroyMethod = "close")
    S3Client clienteS3(PropiedadesFicheros propiedades) {
        PropiedadesFicheros.S3 s3 = propiedades.s3();
        var constructor = S3Client.builder()
                .region(Region.of(s3.region()))
                .credentialsProvider(credenciales(s3))
                .serviceConfiguration(S3Configuration.builder().pathStyleAccessEnabled(s3.pathStyle()).build())
                // Las sumas de comprobación nuevas del SDK solo cuando la operación las exige: los
                // servicios compatibles con S3 no siempre las admiten.
                .requestChecksumCalculation(RequestChecksumCalculation.WHEN_REQUIRED)
                .responseChecksumValidation(ResponseChecksumValidation.WHEN_REQUIRED);
        if (StringUtils.hasText(s3.endpoint())) {
            constructor.endpointOverride(URI.create(s3.endpoint()));
        }
        return constructor.build();
    }

    @Bean(destroyMethod = "close")
    S3Presigner firmadorS3(PropiedadesFicheros propiedades) {
        PropiedadesFicheros.S3 s3 = propiedades.s3();
        var constructor = S3Presigner.builder()
                .region(Region.of(s3.region()))
                .credentialsProvider(credenciales(s3))
                .serviceConfiguration(S3Configuration.builder().pathStyleAccessEnabled(s3.pathStyle()).build());
        if (StringUtils.hasText(s3.endpoint())) {
            constructor.endpointOverride(URI.create(s3.endpoint()));
        }
        return constructor.build();
    }

    @Bean
    Almacen almacen(S3Client s3, S3Presigner firmador, PropiedadesFicheros propiedades) {
        return new AlmacenS3(s3, firmador, propiedades.s3().bucket());
    }

    private static AwsCredentialsProvider credenciales(PropiedadesFicheros.S3 s3) {
        if (StringUtils.hasText(s3.accessKey())) {
            return StaticCredentialsProvider.create(AwsBasicCredentials.create(s3.accessKey(), s3.secretKey()));
        }
        return DefaultCredentialsProvider.builder().build();
    }
}
