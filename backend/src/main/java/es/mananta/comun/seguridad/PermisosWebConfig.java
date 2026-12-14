package es.mananta.comun.seguridad;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/** Registra la comprobación de {@link RequierePermiso} en toda la API. */
@Configuration(proxyBeanMethods = false)
class PermisosWebConfig implements WebMvcConfigurer {

    @Override
    public void addInterceptors(InterceptorRegistry registro) {
        registro.addInterceptor(new InterceptorPermisos()).addPathPatterns("/api/**").order(InterceptorPermisos.ORDEN);
    }
}
