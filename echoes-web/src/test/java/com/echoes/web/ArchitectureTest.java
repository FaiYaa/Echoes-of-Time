package com.echoes.web;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.library.dependencies.SlicesRuleDefinition;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

/**
 * 分层规范的构建门禁。
 *
 * <p>光靠目录约定，几个月后必然被破坏。这些规则让「违反分层」在 {@code mvn test} 阶段
 * 就把构建打红，而不是等到某天有人发现 domain 里冒出了 Controller。
 *
 * <p>依赖方向：{@code interfaces → application → domain ← infrastructure}。
 * domain 是圆心，谁都能依赖它，它谁都不依赖。
 *
 * <p>本测试不需要数据库，属于 surefire 的单元测试。
 */
class ArchitectureTest {

    private static final String BASE = "com.echoes.web";

    private static final String INTERFACES = BASE + ".interfaces..";
    private static final String APPLICATION = BASE + ".application..";
    private static final String DOMAIN = BASE + ".domain..";
    private static final String INFRASTRUCTURE = BASE + ".infrastructure..";

    /** 分层规则只看 echoes-web。 */
    private final JavaClasses classes = new ClassFileImporter()
            .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
            .importPackages(BASE);

    /** 禁 record 这类全工程规则要连 echoes-common 一起看（它在 web 测试的 classpath 上）。 */
    private final JavaClasses allEchoesClasses = new ClassFileImporter()
            .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
            .importPackages("com.echoes");

    @Test
    @DisplayName("domain 层不得依赖任何外层")
    void domain层不得依赖外层() {
        noClasses().that().resideInAPackage(DOMAIN)
                .should().dependOnClassesThat()
                .resideInAnyPackage(APPLICATION, INTERFACES, INFRASTRUCTURE)
                .because("domain 是圆心：谁都能依赖它，它谁都不依赖")
                .check(classes);
    }

    @Test
    @DisplayName("domain 层不得依赖 Web / 持久化框架")
    void domain层不得依赖框架() {
        noClasses().that().resideInAPackage(DOMAIN)
                .should().dependOnClassesThat().resideInAnyPackage(
                        "org.springframework.data..",
                        "org.springframework.web..",
                        "org.springframework.stereotype..",
                        "jakarta.servlet..")
                .because("领域层允许保留三处有意的例外（见 README「分层约定」）：JPA 注解、"
                        + "端口签名里的 org.springframework.core.io、错误码携带的 HttpStatus；"
                        + "其余框架一律不得渗入")
                .check(classes);
    }

    @Test
    @DisplayName("HttpStatus 只允许出现在 domain.error")
    void HttpStatus只允许出现在错误码上() {
        noClasses().that().resideInAPackage(DOMAIN)
                .and().resideOutsideOfPackage(BASE + ".domain.error..")
                .should().dependOnClassesThat().resideInAPackage("org.springframework.http..")
                .because("HTTP 状态码是错误码对外契约的一部分（ErrorCode 接口要求），"
                        + "但除错误码之外，领域层不该知道 HTTP 的存在")
                .check(classes);
    }

    @Test
    @DisplayName("application 层不得依赖 interfaces 或 infrastructure")
    void application层不得依赖interfaces或infrastructure() {
        noClasses().that().resideInAPackage(APPLICATION)
                .should().dependOnClassesThat().resideInAnyPackage(INTERFACES, INFRASTRUCTURE)
                .because("应用层只应通过 domain 里的仓储接口与出站端口触达外部世界")
                .check(classes);
    }

    @Test
    @DisplayName("interfaces 层不得直接碰持久化")
    void interfaces层不得直接碰持久化() {
        noClasses().that().resideInAPackage(INTERFACES)
                .should().dependOnClassesThat().resideInAPackage(BASE + ".infrastructure.persistence..")
                .because("Controller 必须经由应用服务，不能直接查库")
                .check(classes);
    }

    @Test
    @DisplayName("Controller 只能待在 interfaces.rest")
    void Controller只能待在interfaces层() {
        classes().that().haveSimpleNameEndingWith("Controller")
                .should().resideInAPackage(BASE + ".interfaces.rest..")
                .check(classes);
    }

    @Test
    @DisplayName("@Entity 只能待在 domain.model")
    void 实体只能待在domain层() {
        classes().that().areAnnotatedWith(jakarta.persistence.Entity.class)
                .should().resideInAPackage(BASE + ".domain.model..")
                .check(classes);
    }

    @Test
    @DisplayName("Spring Data 仓储只能待在 infrastructure.persistence")
    void SpringData仓储只能待在基础设施层() {
        classes().that().areAssignableTo(org.springframework.data.repository.Repository.class)
                .should().resideInAPackage(BASE + ".infrastructure.persistence..")
                .because("domain.repository 下的必须是不含技术细节的纯抽象接口")
                .check(classes);
    }

    @Test
    @DisplayName("应用服务不得出现在 domain 或 infrastructure")
    void 应用服务只能待在application层() {
        classes().that().haveSimpleNameEndingWith("Service")
                .and().resideOutsideOfPackage(INFRASTRUCTURE)
                .should().resideInAPackage(APPLICATION)
                .because("infrastructure 下允许有技术性的 *Service（如 JwtTokenService），"
                        + "但业务应用服务一律归 application")
                .check(classes);
    }

    @Test
    @DisplayName("全工程禁止使用 record，数据类一律 Lombok")
    void 禁止使用record() {
        noClasses().that().resideInAPackage("com.echoes..")
                .should().beRecords()
                .because("本工程统一用 Lombok @Data 表达数据类，访问器一律 getXxx()/isXxx()；"
                        + "record 的 xxx() 风格会与 @Getter 生成的实体访问器分裂成两套")
                .check(allEchoesClasses);
    }

    @Test
    @DisplayName("四层之间不得有循环依赖")
    void 分层之间不得循环依赖() {
        SlicesRuleDefinition.slices()
                .matching(BASE + ".(*)..")
                .should().beFreeOfCycles()
                .check(classes);
    }
}
