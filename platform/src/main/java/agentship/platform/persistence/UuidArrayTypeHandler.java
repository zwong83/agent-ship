package agentship.platform.persistence;

import java.util.UUID;
import org.apache.ibatis.type.ArrayTypeHandler;
import org.apache.ibatis.type.MappedTypes;

/** Materialize PostgreSQL uuid[] before the attempt-history result set closes. */
@MappedTypes(UUID[].class)
public final class UuidArrayTypeHandler extends ArrayTypeHandler {
    @Override
    protected String resolveTypeName(Class<?> type) {
        return type == UUID.class ? "uuid" : super.resolveTypeName(type);
    }
}
