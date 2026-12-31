package com.beverage.platform;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;

import com.tngtech.archunit.base.DescribedPredicate;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.domain.JavaField;
import com.tngtech.archunit.core.domain.JavaMethodCall;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.lang.ArchCondition;
import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.lang.ConditionEvents;
import com.tngtech.archunit.lang.SimpleConditionEvent;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.fields;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.library.dependencies.SlicesRuleDefinition.slices;

/**
 * ArchUnit 架构依赖守卫：固化 docs/02-ARCHITECTURE.md §2.1 的模块化单体分包边界与 AGENTS.md 红线。
 * 注意：本测试为必经门禁，严禁以任何理由删除、放宽或跳过（AGENTS.md §6.4 反作弊铁律）。
 */
class ArchitectureGuardTest {

    /** docs/02 §2.1 模块清单 */
    private static final List<String> BUSINESS_MODULES = List.of(
            "auth", "customer", "product", "warehouse", "order", "payment",
            "credit", "dist", "sfa", "invoice", "export", "job");

    private static final String[] BUSINESS_PACKAGES = BUSINESS_MODULES.stream()
            .map(module -> "com.beverage.platform." + module + "..")
            .toArray(String[]::new);

    /** docs/02 §2.1 分包依赖方向：模块 -> 允许依赖的模块（common 为公共基础设施，所有模块可依赖） */
    private static final Map<String, Set<String>> ALLOWED_MODULE_DEPENDENCIES = Map.ofEntries(
            Map.entry("auth", Set.of("common")),
            Map.entry("customer", Set.of("auth", "common")),
            Map.entry("product", Set.of("common")),
            Map.entry("warehouse", Set.of("product", "common")),
            Map.entry("order", Set.of("product", "warehouse", "customer", "common")),
            Map.entry("payment", Set.of("order", "common")),
            // Sprint 2 Task 2.1：credit 通过 payment.facade.CreditRepayPaymentFacade 发起 CREDIT_REPAY 线上还款支付（仅新增 credit -> payment，不放宽其他边界）
            Map.entry("credit", Set.of("order", "customer", "payment", "common")),
            Map.entry("dist", Set.of("order", "credit", "common")),
            Map.entry("sfa", Set.of("customer", "product", "common")),
            Map.entry("invoice", Set.of("order", "common")),
            // Sprint 2 Task 2.4：export 仅依赖 common（只读 JdbcTemplate 报表查询，不引用任何业务模块内部类）
            Map.entry("export", Set.of("common")),
            // Task 1.6 M4 红队修复：job 调度器需要调用 payment.facade.PaymentCompensationFacade（仅新增 job -> payment，不放宽任何其他边界）
            Map.entry("job", Set.of("order", "credit", "dist", "customer", "payment", "common")));

    private static final ArchCondition<JavaField> NOT_FLOAT_OR_DOUBLE =
            new ArchCondition<>("不得使用 float / double（含包装类型）") {
                @Override
                public void check(JavaField field, ConditionEvents events) {
                    String typeName = field.getRawType().getName();
                    if ("float".equals(typeName) || "double".equals(typeName)
                            || "java.lang.Float".equals(typeName) || "java.lang.Double".equals(typeName)) {
                        events.add(SimpleConditionEvent.violated(field,
                                field.getFullName() + " 使用了禁用类型 " + typeName));
                    }
                }
            };

    private static final DescribedPredicate<JavaMethodCall> CALL_DELETE_BATCH_IDS =
            DescribedPredicate.describe("call deleteBatchIds",
                    call -> "deleteBatchIds".equals(call.getName()));

    /** 每次测试独立导入主代码（不含测试类），空包规则统一 allowEmptyShould(true) */
    private static JavaClasses importMainClasses() {
        return new ClassFileImporter()
                .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
                .importPackages("com.beverage.platform");
    }

    @Test
    void common_must_not_depend_on_any_business_module() {
        ArchRule rule = noClasses()
                .that().resideInAPackage("com.beverage.platform.common..")
                .should().dependOnClassesThat().resideInAnyPackage(BUSINESS_PACKAGES)
                .allowEmptyShould(true);
        rule.check(importMainClasses());
    }

    @Test
    void module_dependencies_must_follow_docs_02_direction() {
        List<String> allModules = new ArrayList<>(BUSINESS_MODULES);
        allModules.add("common");
        JavaClasses classes = importMainClasses();
        for (String module : BUSINESS_MODULES) {
            Set<String> allowed = ALLOWED_MODULE_DEPENDENCIES.get(module);
            String[] forbidden = allModules.stream()
                    .filter(other -> !other.equals(module) && !allowed.contains(other))
                    .map(other -> "com.beverage.platform." + other + "..")
                    .toArray(String[]::new);
            ArchRule rule = noClasses()
                    .that().resideInAPackage("com.beverage.platform." + module + "..")
                    .should().dependOnClassesThat().resideInAnyPackage(forbidden)
                    .allowEmptyShould(true);
            rule.check(classes);
        }
    }

    @Test
    void top_level_packages_must_be_free_of_cycles() {
        ArchRule rule = slices()
                .matching("com.beverage.platform.(*)..")
                .should().beFreeOfCycles()
                .allowEmptyShould(true);
        rule.check(importMainClasses());
    }

    @Test
    void cross_module_must_not_depend_on_other_modules_internal_service_mapper_or_entity() {
        JavaClasses classes = importMainClasses();
        for (String module : BUSINESS_MODULES) {
            String[] internals = {
                    "com.beverage.platform." + module + ".service..",
                    "com.beverage.platform." + module + ".mapper..",
                    "com.beverage.platform." + module + ".entity.."
            };
            ArchRule rule = noClasses()
                    .that().resideOutsideOfPackage("com.beverage.platform." + module + "..")
                    .should().dependOnClassesThat().resideInAnyPackage(internals)
                    .allowEmptyShould(true);
            rule.check(classes);
        }
    }

    @Test
    void must_not_call_removed_deleteBatchIds() {
        ArchRule rule = noClasses()
                .should().callMethodWhere(CALL_DELETE_BATCH_IDS)
                .allowEmptyShould(true);
        rule.check(importMainClasses());
    }

    @Test
    void entity_and_dto_fields_must_not_use_float_or_double() {
        ArchRule rule = fields()
                .that().areDeclaredInClassesThat().resideInAnyPackage("..entity..", "..dto..")
                .should(NOT_FLOAT_OR_DOUBLE)
                .allowEmptyShould(true);
        rule.check(importMainClasses());
    }
}
