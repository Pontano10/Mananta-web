package es.mananta.comun.tareas;

import javax.sql.DataSource;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.EnableScheduling;

import net.javacrumbs.shedlock.core.LockProvider;
import net.javacrumbs.shedlock.provider.jdbctemplate.JdbcTemplateLockProvider;
import net.javacrumbs.shedlock.spring.annotation.EnableSchedulerLock;

/**
 * Tareas programadas con bloqueo en la base de datos (ADR-0005): con varias réplicas del backend, cada
 * tarea marcada con {@code @SchedulerLock} la ejecuta una sola a la vez. El bloqueo se aplica a la
 * llamada al método, también fuera del planificador. Tabla {@code shedlock} (V1); hora de la base.
 */
@Configuration(proxyBeanMethods = false)
@EnableSchedulerLock(defaultLockAtMostFor = "PT10M")
public class TareasConfig {

    @Bean
    LockProvider proveedorBloqueos(DataSource origen) {
        return new JdbcTemplateLockProvider(JdbcTemplateLockProvider.Configuration.builder()
                .withJdbcTemplate(new JdbcTemplate(origen))
                .usingDbTime()
                .build());
    }

    /**
     * El planificador se puede apagar ({@code mananta.tareas.programadas=false}): las pruebas llaman a las
     * tareas directamente para controlar cuándo se ejecutan.
     */
    @Configuration(proxyBeanMethods = false)
    @EnableScheduling
    @ConditionalOnProperty(name = "mananta.tareas.programadas", havingValue = "true", matchIfMissing = true)
    static class Planificador {
    }
}
