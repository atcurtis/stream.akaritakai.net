package net.akaritakai.stream.models.quartz.request;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import com.fasterxml.jackson.databind.annotation.JsonPOJOBuilder;
import lombok.Builder;
import lombok.Value;
import net.akaritakai.stream.models.quartz.KeyEntry;
import net.akaritakai.stream.scheduling.Utils;
import org.quartz.Job;
import org.quartz.JobBuilder;
import org.quartz.JobDataMap;

import java.util.Map;
import java.util.Optional;

@Value
@Builder
@JsonDeserialize(builder = CreateJobRequest.CreateJobRequestBuilder.class)
public class CreateJobRequest {
    String key;

    @JsonInclude(JsonInclude.Include.NON_NULL)
    KeyEntry jobKey;
    String description;
    @JsonInclude(JsonInclude.Include.NON_NULL)
    String jobClass;
    boolean durability;
    boolean shouldRecover;

    Map<String, String> jobDataMap;

    boolean shouldReplace;

    boolean storeNonDurableWhileAwaitingScheduling;

    public JobBuilder toJobBuilder() throws ClassNotFoundException {
        JobBuilder builder = JobBuilder.newJob(Class.forName(jobClass).asSubclass(Job.class))
                .withIdentity(Utils.jobKey(getJobKey()))
                .storeDurably(isDurability())
                .requestRecovery(isShouldRecover());
        Optional.ofNullable(getDescription()).ifPresent(builder::withDescription);
        Optional.ofNullable(getJobDataMap()).map(JobDataMap::new).ifPresent(builder::setJobData);
        return builder;
    }

    @JsonPOJOBuilder(withPrefix = "")
    public static class CreateJobRequestBuilder {
    }
}
