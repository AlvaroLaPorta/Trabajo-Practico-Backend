package ar.edu.debates.debate.feature.outbox.job;

import ar.edu.debates.debate.feature.outbox.service.DebateOutboxDispatchService;
import org.quartz.DisallowConcurrentExecution;
import org.quartz.Job;
import org.quartz.JobExecutionContext;
import org.quartz.JobExecutionException;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.Instant;

@DisallowConcurrentExecution
public class DebateOutboxJob implements Job {
    @Autowired
    private DebateOutboxDispatchService dispatchService;

    @Override
    public void execute(JobExecutionContext context) throws JobExecutionException {
        try {
            dispatchService.dispatch(Instant.now());
        } catch (RuntimeException exception) {
            throw new JobExecutionException("No se pudo despachar el outbox de debates", exception);
        }
    }
}
