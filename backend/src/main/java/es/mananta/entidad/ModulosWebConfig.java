package es.mananta.entidad;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import es.mananta.entidad.api.ModuloOpcional;

/** Aplica {@link InterceptorModulos} a la API de cada módulo opcional. */
@Configuration(proxyBeanMethods = false)
class ModulosWebConfig implements WebMvcConfigurer {

    private final ModuloService modulos;

    ModulosWebConfig(ModuloService modulos) {
        this.modulos = modulos;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registro) {
        var registroModulos = registro.addInterceptor(new InterceptorModulos(modulos)).order(InterceptorModulos.ORDEN);
        for (ModuloOpcional modulo : ModuloOpcional.values()) {
            registroModulos.addPathPatterns(modulo.prefijoApi(), modulo.prefijoApi() + "/**");
        }
    }
}
