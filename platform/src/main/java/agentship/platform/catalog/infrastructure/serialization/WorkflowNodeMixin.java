package agentship.platform.catalog.infrastructure.serialization;

import agentship.platform.catalog.domain.model.WorkflowNodeRecord;
import com.fasterxml.jackson.annotation.JsonInclude;
import org.springframework.boot.jackson.JsonMixin;

/** Keep absent node options out of API responses and existing idempotency fingerprints. */
@JsonMixin(WorkflowNodeRecord.class)
@JsonInclude(JsonInclude.Include.NON_NULL)
abstract class WorkflowNodeMixin {}
