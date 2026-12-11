package es.mananta.comun.correo;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/** Cola de correo. El cliente SMTP ({@code EmailClient}) lo crea el starter de sendmail. */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(PropiedadesCorreo.class)
class CorreoConfig {
}
