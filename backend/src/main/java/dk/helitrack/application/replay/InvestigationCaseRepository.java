package dk.helitrack.application.replay;

import dk.helitrack.domain.replay.InvestigationCase;
import java.util.List;
import java.util.Optional;

/**
 * Persistence port for saving and reopening {@link InvestigationCase} workspaces (Sub-Task 3.1.4).
 */
public interface InvestigationCaseRepository {

  InvestigationCase save(InvestigationCase investigationCase);

  Optional<InvestigationCase> findById(String caseId);

  List<InvestigationCase> findAll();
}
