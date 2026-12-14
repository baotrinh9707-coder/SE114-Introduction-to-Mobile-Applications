package vn.edu.uit.nearby.nearby_backend.shared.runtime;

import org.springframework.context.annotation.Condition;
import org.springframework.context.annotation.ConditionContext;
import org.springframework.core.type.AnnotatedTypeMetadata;

/**
 * True when this instance has the {@code worker} runtime role (ADR-12, NFR-20).
 */
public class WorkerRoleCondition implements Condition {

	@Override
	public boolean matches(ConditionContext context, AnnotatedTypeMetadata metadata) {
		return RuntimeRole.of(context.getEnvironment()).contains(RuntimeRole.WORKER);
	}

}
