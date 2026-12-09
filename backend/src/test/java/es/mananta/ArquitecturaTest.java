package es.mananta;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.library.dependencies.SlicesRuleDefinition.slices;

import java.util.List;

import com.tngtech.archunit.base.DescribedPredicate;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.lang.CompositeArchRule;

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
}
