package agentship.platform.persistence;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.builder.xml.XMLMapperBuilder;
import org.apache.ibatis.mapping.SqlCommandType;
import org.apache.ibatis.session.Configuration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.AnnotatedBeanDefinition;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.core.type.filter.AnnotationTypeFilter;

class MapperContractTest {
    private static final Pattern SQL_LITERAL = Pattern.compile("'(?:''|[^'])*'");

    @Test
    void allMapperMethodsResolveWithAndWithoutOptionalFilters() throws Exception {
        var config = new Configuration();
        config.getTypeHandlerRegistry().register("agentship.platform.persistence");
        var scanner = new ClassPathScanningCandidateComponentProvider(false) {
            @Override
            protected boolean isCandidateComponent(AnnotatedBeanDefinition definition) {
                return definition.getMetadata().isInterface();
            }
        };
        scanner.addIncludeFilter(new AnnotationTypeFilter(Mapper.class));
        for (var mapper : scanner.findCandidateComponents("agentship.platform")) {
            config.addMapper(Class.forName(mapper.getBeanClassName()));
        }
        var resolver = new PathMatchingResourcePatternResolver();
        var files = resolver.getResources("classpath*:mapper/**/*.xml");
        var mappers = config.getMapperRegistry().getMappers();
        assertEquals(mappers.size(), files.length, "Every mapper needs one XML resource");
        for (var file : files) {
            try (var input = file.getInputStream()) {
                new XMLMapperBuilder(input, config, file.toString(), config.getSqlFragments()).parse();
            }
        }
        assertFalse(mappers.isEmpty());
        for (var mapper : mappers) {
            for (var method : mapper.getMethods()) {
                if (method.isDefault()) continue;
                String id = mapper.getName() + "." + method.getName();
                var statement = config.getMappedStatement(id);
                for (var parameters : List.of(inputs(false), inputs(true))) {
                    var bound = statement.getBoundSql(parameters);
                    var sql = bound.getSql();
                    // A placeholder inside a quoted value (for example 'run:start') cannot be bound.
                    long placeholders = SQL_LITERAL.matcher(sql).replaceAll("").chars().filter(c -> c == '?').count();
                    assertEquals(bound.getParameterMappings().size(), placeholders, id);
                    if (statement.getSqlCommandType() == SqlCommandType.SELECT && sql.contains("RETURNING")) {
                        assertTrue(statement.isDirtySelect() && statement.isFlushCacheRequired(), id);
                    }
                }
            }
        }
    }

    private static Map<String, Object> inputs(boolean enabled) {
        Map<String, Object> values = new HashMap<>();
        for (String name : List.of("artifacts", "ids", "attempts")) {
            values.put(name, List.of(UUID.randomUUID(), UUID.randomUUID()));
        }
        if (enabled) {
            for (String name : List.of("after", "afterId", "afterTask", "afterTime", "catalog", "lockForShare",
                    "ownerOnly", "pairing", "project", "query", "skipLocked", "usableFlow")) {
                values.put(name, true);
            }
        }
        return values;
    }
}
