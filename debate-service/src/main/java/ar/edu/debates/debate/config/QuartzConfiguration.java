package ar.edu.debates.debate.config;

import ar.edu.debates.debate.feature.lifecycle.job.DebateLifecycleJob;
import ar.edu.debates.debate.feature.outbox.job.DebateOutboxJob;
import org.quartz.JobBuilder;
import org.quartz.JobDetail;
import org.quartz.SimpleScheduleBuilder;
import org.quartz.Trigger;
import org.quartz.TriggerBuilder;
import org.quartz.spi.TriggerFiredBundle;
import org.springframework.beans.factory.config.AutowireCapableBeanFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.quartz.SchedulerFactoryBeanCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.quartz.SpringBeanJobFactory;

@Configuration
public class QuartzConfiguration {
    @Bean
    SchedulerFactoryBeanCustomizer debateQuartzJobFactory(
            AutowireCapableBeanFactory beanFactory) {
        return scheduler -> scheduler.setJobFactory(new SpringBeanJobFactory() {
            @Override
            protected Object createJobInstance(TriggerFiredBundle bundle) throws Exception {
                Object job = super.createJobInstance(bundle);
                beanFactory.autowireBean(job);
                return job;
            }
        });
    }

    @Bean
    JobDetail debateLifecycleJobDetail() {
        return JobBuilder.newJob(DebateLifecycleJob.class)
                .withIdentity("debate-lifecycle")
                .storeDurably()
                .build();
    }

    @Bean
    Trigger debateLifecycleTrigger(@Qualifier("debateLifecycleJobDetail") JobDetail debateLifecycleJobDetail) {
        return TriggerBuilder.newTrigger()
                .forJob(debateLifecycleJobDetail)
                .withIdentity("debate-lifecycle-trigger")
                .startNow()
                .withSchedule(SimpleScheduleBuilder.simpleSchedule()
                        .withIntervalInSeconds(30)
                        .repeatForever())
                .build();
    }

    @Bean
    JobDetail debateOutboxJobDetail() {
        return JobBuilder.newJob(DebateOutboxJob.class)
                .withIdentity("debate-outbox")
                .storeDurably()
                .build();
    }

    @Bean
    Trigger debateOutboxTrigger(@Qualifier("debateOutboxJobDetail") JobDetail debateOutboxJobDetail) {
        return TriggerBuilder.newTrigger()
                .forJob(debateOutboxJobDetail)
                .withIdentity("debate-outbox-trigger")
                .startNow()
                .withSchedule(SimpleScheduleBuilder.simpleSchedule()
                        .withIntervalInSeconds(10)
                        .repeatForever())
                .build();
    }
}
