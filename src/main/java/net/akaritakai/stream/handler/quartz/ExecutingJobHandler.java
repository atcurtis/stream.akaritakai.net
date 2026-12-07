package net.akaritakai.stream.handler.quartz;

import io.vertx.core.http.HttpServerRequest;
import io.vertx.core.http.HttpServerResponse;
import net.akaritakai.stream.CheckAuth;
import net.akaritakai.stream.handler.AbstractHandler;
import net.akaritakai.stream.models.quartz.JobEntry;
import net.akaritakai.stream.models.quartz.JobExecution;
import net.akaritakai.stream.models.quartz.KeyEntry;
import net.akaritakai.stream.models.quartz.request.ExecutingJobsRequest;
import net.akaritakai.stream.models.quartz.response.ExecutingJobsResponse;
import org.apache.commons.lang3.Validate;
import org.quartz.Scheduler;

import java.time.Duration;
import java.time.Instant;
import java.util.*;
import java.util.stream.Collectors;

public class ExecutingJobHandler extends AbstractHandler<ExecutingJobsRequest> {

    private final Scheduler _scheduler;

    public ExecutingJobHandler(Scheduler scheduler, CheckAuth checkAuth) {
        super(ExecutingJobsRequest.class, checkAuth);
        _scheduler = scheduler;
    }

    @Override
    protected void validateRequest(ExecutingJobsRequest request) {
        Validate.notNull(request, "request cannot be null");
    }

    @Override
    protected void handleAuthorized(HttpServerRequest httpRequest, ExecutingJobsRequest request, HttpServerResponse response) {
        try {
            ExecutingJobsResponse jobsResponse = ExecutingJobsResponse.builder()
                    .jobs(_scheduler.getCurrentlyExecutingJobs().stream().map(job -> JobExecution.builder()
                                    .recovering(job.isRecovering())
                                    .recoveringTriggerKey(Optional.ofNullable(job.getRecoveringTriggerKey())
                                            .map(KeyEntry::fromTriggerKey).orElse(null))
                                    .refireCount(job.getRefireCount())
                                    .mergedJobDataMap(new JobDataMapAdaptor(job.getMergedJobDataMap()))
                                    .jobDetail(JobEntry.builder()
                                            .key(KeyEntry.fromJobKey(job.getJobDetail().getKey()))
                                            .clazz(job.getJobDetail().getJobClass().getName())
                                            .jobDataMap(Optional.ofNullable(job.getJobDetail().getJobDataMap())
                                                    .map(JobDataMapAdaptor::new).orElse(null))
                                            .description(job.getJobDetail().getDescription())
                                            .durable(job.getJobDetail().isDurable())
                                            .persist(job.getJobDetail().isPersistJobDataAfterExecution())
                                            .concurrent(!job.getJobDetail().isConcurrentExectionDisallowed())
                                            .recoverable(job.getJobDetail().requestsRecovery())
                                            .build())
                                    .jobInstance(String.valueOf(job.getJobInstance()))
                                    .fireTime(job.getFireTime().toInstant())
                                    .scheduledFireTime(Optional.ofNullable(job.getScheduledFireTime())
                                            .map(Date::toInstant).orElse(null))
                                    .previousFireTime(Optional.ofNullable(job.getPreviousFireTime())
                                            .map(Date::toInstant).orElse(null))
                                    .nextFireTime(Optional.ofNullable(job.getNextFireTime())
                                            .map(Date::toInstant).orElse(null))
                                    .fireInstanceId(job.getFireInstanceId())
                                    .result(String.valueOf(job.getResult()))
                                    .jobRunTime(Optional.of(job.getJobRunTime())
                                            .filter(i -> i >= 0).map(Duration::ofMillis)
                                            .orElseGet(() -> Duration.between(job.getFireTime().toInstant(), Instant.now())))
                                    .build())
                            .collect(Collectors.toList()))
                    .build();
            handleSuccess(OBJECT_MAPPER.writeValueAsString(jobsResponse), "text/plain", response);
        } catch (Exception e) {
            handleFailure("Error exiting standby", response, e);
        }
    }

}
