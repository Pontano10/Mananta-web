package es.mananta.comun.ficheros;

import java.io.InputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;

import org.springframework.http.ContentDisposition;

import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;

/** {@link Almacen} sobre la API S3 (AWS SDK v2): SeaweedFS en el VPS y S3 en AWS, sin cambiar código. */
class AlmacenS3 implements Almacen {

    private final S3Client s3;
    private final S3Presigner firmador;
    private final String bucket;

    AlmacenS3(S3Client s3, S3Presigner firmador, String bucket) {
        this.s3 = s3;
        this.firmador = firmador;
        this.bucket = bucket;
    }

    @Override
    public void guardar(String clave, Path origen, long tamano, String tipoMime) {
        s3.putObject(PutObjectRequest.builder()
                        .bucket(bucket)
                        .key(clave)
                        .contentType(tipoMime)
                        .contentLength(tamano)
                        .build(),
                RequestBody.fromFile(origen));
    }

    @Override
    public InputStream abrir(String clave) {
        try {
            return s3.getObject(GetObjectRequest.builder().bucket(bucket).key(clave).build());
        } catch (NoSuchKeyException e) {
            throw new IllegalStateException("Falta en el almacén el contenido de un fichero registrado", e);
        }
    }

    @Override
    public void borrar(String clave) {
        s3.deleteObject(peticion -> peticion.bucket(bucket).key(clave));
    }

    @Override
    public URI urlTemporal(String clave, Duration vida, String nombreDescarga, String tipoMime) {
        String disposicion = ContentDisposition.attachment()
                .filename(nombreDescarga, StandardCharsets.UTF_8)
                .build()
                .toString();
        var firmada = firmador.presignGetObject(peticion -> peticion
                .signatureDuration(vida)
                .getObjectRequest(get -> get
                        .bucket(bucket)
                        .key(clave)
                        .responseContentDisposition(disposicion)
                        .responseContentType(tipoMime)));
        try {
            return firmada.url().toURI();
        } catch (java.net.URISyntaxException e) {
            throw new IllegalStateException("Dirección firmada no válida", e);
        }
    }
}
