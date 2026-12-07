package ar.edu.debates.debate.feature.lifecycle.job;

import ar.edu.debates.debate.feature.debates.service.DebateResultFinalizationService;
import ar.edu.debates.debate.feature.debates.service.DebateStateService;
import ar.edu.debates.debate.feature.debates.service.DebateParticipationService;
import org.quartz.DisallowConcurrentExecution;
import org.quartz.Job;
import org.quartz.JobExecutionContext;
import org.quartz.JobExecutionException;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.Instant;

@DisallowConcurrentExecution
public class DebateLifecycleJob implements Job {
    @Autowired
    private DebateStateService stateService;

    @Autowired
    private DebateParticipationService participationService;

    @Autowired
    private DebateResultFinalizationService resultFinalizationService;

    @Override
    public void execute(JobExecutionContext context) throws JobExecutionException {
        try {
            Instant now = Instant.now();
            participationService.assignWaitingMediators(now);
            stateService.processScheduledTransitions(now);
            resultFinalizationService.enqueueFinalizedResults();
        } catch (RuntimeException exception) {
            throw new JobExecutionException("No se pudo procesar el ciclo de debates", exception);
        }
    }
}
