package es.mananta;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.methods;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.library.dependencies.SlicesRuleDefinition.slices;

import java.util.List;
import java.util.Set;

import com.tngtech.archunit.base.DescribedPredicate;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaMethod;
import com.tngtech.archunit.core.domain.properties.CanBeAnnotated;
import com.tngtech.archunit.lang.ArchCondition;
import com.tngtech.archunit.lang.ConditionEvents;
import com.tngtech.archunit.lang.SimpleConditionEvent;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.lang.CompositeArchRule;

import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import es.mananta.comun.multientidad.ContextoEntidad;
import es.mananta.comun.multientidad.EntidadScoped;
import es.mananta.comun.seguridad.InterceptorPermisos;
import es.mananta.comun.seguridad.SoloSuperAdmin;
import jakarta.persistence.Entity;

/**
 * Reglas de arquitectura (CLAUDE.md §4, ADR-0005). Si una falla, no se relaja la regla: se corrige el
 * diseño o se registra una decisión nueva.
 */
@AnalyzeClasses(packages = "es.mananta", importOptions = ImportOption.DoNotIncludeTests.class)
class ArquitecturaTest {

    /** Módulos de dominio. Al añadir uno, se añade aquí y en ARQUITECTURA.md §2. */
    static final List<String> DOMINIOS = List.of(
            "plataforma", "entidad", "acceso", "censo", "tablon", "calendario", "documentos",
            "secretaria", "tesoreria", "reservas", "suscripcion", "donativos", "facturacion");

    @ArchTest
    static final ArchRule COMUN_NO_DEPENDE_DE_DOMINIOS = noClasses()
            .that().resideInAPackage("es.mananta.comun..")
            .should().dependOnClassesThat().resideInAnyPackage(
                    DOMINIOS.stream().map(d -> "es.mananta." + d + "..").toArray(String[]::new))
            .because("comun es la base de todos los módulos y no puede conocer ninguno");

    @ArchTest
    static final ArchRule SIN_CICLOS_ENTRE_MODULOS = slices()
            .matching("es.mananta.(*)..")
            .should().beFreeOfCycles();

    /**
     * Un módulo solo usa de otro sus servicios públicos ({@code *Service}) y sus tipos de intercambio
     * (paquete {@code api}); nunca sus repositorios, entidades JPA ni controladores.
     */
    @ArchTest
    static final ArchRule MODULOS_SE_COMUNICAN_POR_SU_API = CompositeArchRule.of(
            DOMINIOS.stream().map(ArquitecturaTest::soloApiPublicaDe).toList());

    private static ArchRule soloApiPublicaDe(String dominio) {
        String paquete = "es.mananta." + dominio + "..";
        DescribedPredicate<JavaClass> internaDelModulo = new DescribedPredicate<>(
                "clases internas del módulo " + dominio) {
            @Override
            public boolean test(JavaClass clase) {
                return clase.getPackageName().startsWith("es.mananta." + dominio)
                        && !clase.getSimpleName().endsWith("Service")
                        && !clase.getPackageName().startsWith("es.mananta." + dominio + ".api");
            }
        };
        return noClasses()
                .that().resideOutsideOfPackage(paquete)
                .and().resideInAPackage("es.mananta..")
                .should().dependOnClassesThat(internaDelModulo)
                .because("los módulos se comunican solo por sus *Service y su paquete api");
    }

    /**
     * Tablas de plataforma, que no pertenecen a una sola entidad (ADR-0003). Añadir una aquí exige
     * justificarlo en la revisión: todo lo demás es de una entidad y extiende {@link EntidadScoped}.
     */
    static final Set<String> TABLAS_DE_PLATAFORMA = Set.of(
            "es.mananta.entidad.Entidad",
            "es.mananta.acceso.Usuario",
            "es.mananta.acceso.Membresia");

    @ArchTest
    static final ArchRule ENTIDADES_DE_NEGOCIO_EXTIENDEN_ENTIDAD_SCOPED = classes()
            .that().areAnnotatedWith(Entity.class)
            .and(new DescribedPredicate<JavaClass>("no son tablas de plataforma") {
                @Override
                public boolean test(JavaClass clase) {
                    return !TABLAS_DE_PLATAFORMA.contains(clase.getName());
                }
            })
            .should().beAssignableTo(EntidadScoped.class)
            .because("los datos de negocio llevan entidad_id y pasan por el filtro común (ADR-0003)");

    /** Solo el filtro de {@code acceso}, tras validar la membresía, abre el contexto de una petición. */
    @ArchTest
    static final ArchRule SOLO_EL_FILTRO_ABRE_EL_CONTEXTO = noClasses()
            .that().doNotHaveFullyQualifiedName("es.mananta.acceso.FiltroContextoEntidad")
            .and().resideOutsideOfPackage("es.mananta.comun.multientidad..")
            .should().callMethod(ContextoEntidad.class, "abrir", java.util.UUID.class, java.util.UUID.class,
                    Set.class)
            .because("la entidad activa solo sale de la sesión validada contra las membresías");

    /** Toda la API de plataforma es solo del SuperAdmin (además de la regla de rutas de la seguridad). */
    @ArchTest
    static final ArchRule CONTROLADORES_DE_PLATAFORMA_SOLO_SUPERADMIN = classes()
            .that().resideInAPackage("es.mananta.plataforma..")
            .and().areAnnotatedWith(RestController.class)
            .should().beAnnotatedWith(SoloSuperAdmin.class)
            .because("solo el SuperAdmin gestiona entidades (S08)");

    /**
     * Todo endpoint declara quién puede usarlo con exactamente una de {@code @RequierePermiso},
     * {@code @SoloSuperAdmin}, {@code @SoloSesion} o {@code @SinSesion}, en el método o en su clase
     * (S14). En el método manda sobre la clase.
     */
    @ArchTest
    static final ArchRule ENDPOINTS_DECLARAN_PERMISO = methods()
            .that().areDeclaredInClassesThat().areAnnotatedWith(RestController.class)
            .and().areMetaAnnotatedWith(RequestMapping.class)
            .should(declararUnaSolaVez())
            .because("un endpoint sin declaración de permiso no puede llegar a producción (S14)");

    private static ArchCondition<JavaMethod> declararUnaSolaVez() {
        return new ArchCondition<>("declarar exactamente un permiso (@RequierePermiso, @SoloSuperAdmin, "
                + "@SoloSesion o @SinSesion)") {
            @Override
            public void check(JavaMethod metodo, ConditionEvents eventos) {
                long enMetodo = declaraciones(metodo);
                long total = enMetodo > 0 ? enMetodo : declaraciones(metodo.getOwner());
                boolean bien = total == 1;
                String mensaje = metodo.getFullName() + (total == 0 ? " no declara permiso"
                        : " declara " + total + " permisos contradictorios");
                eventos.add(new SimpleConditionEvent(metodo, bien, mensaje));
            }
        };
    }

    private static long declaraciones(CanBeAnnotated elemento) {
        return InterceptorPermisos.DECLARACIONES.stream()
                .filter(tipo -> elemento.isAnnotatedWith(tipo) || elemento.isMetaAnnotatedWith(tipo))
                .count();
    }
}
