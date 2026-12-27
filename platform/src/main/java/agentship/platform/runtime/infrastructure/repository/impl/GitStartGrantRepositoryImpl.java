package agentship.platform.runtime.infrastructure.repository.impl;

import agentship.platform.runtime.domain.policy.GitPlanPolicy;
import agentship.platform.runtime.domain.repository.GitStartGrantRepository;
import agentship.platform.runtime.infrastructure.mapper.GitStartGrantMapper;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Repository;

@Repository
public class GitStartGrantRepositoryImpl implements GitStartGrantRepository {
    private final GitStartGrantMapper statements;

    GitStartGrantRepositoryImpl(GitStartGrantMapper statements) {
        this.statements = statements;
    }

    @Override
    public void grant(UUID runId,UUID actor) {
        var run=statements.run(runId);
        for(var op : GitPlanPolicy.operations(run)) statements.grant(Map.of("run",runId,"effect",op.effect(),"target",op.targetId(),"actor",actor));
    }
}
