package es.mananta.facturacion;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/** Configuración de la facturación con VeriFactu (S43). */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(PropiedadesFacturacion.class)
class FacturacionConfig {
}
