package net.akaritakai.stream.handler.quartz;

import io.vertx.core.http.HttpServerRequest;
import io.vertx.core.http.HttpServerResponse;
import net.akaritakai.stream.CheckAuth;
import io.vertx.core.Vertx;
import net.akaritakai.stream.handler.AbstractBlockingHandler;
import net.akaritakai.stream.scheduling.ScheduleManagerMBean;
import net.akaritakai.stream.scheduling.Utils;
import net.akaritakai.stream.models.quartz.KeyEntry;
import net.akaritakai.stream.models.quartz.request.CreateTriggerRequest;
import net.akaritakai.stream.models.quartz.response.CreateTriggerResponse;
import org.apache.commons.lang3.Validate;
import org.quartz.*;

import java.time.Instant;
import java.util.Date;
import java.util.Optional;
import java.util.TimeZone;

import static net.akaritakai.stream.config.GlobalNames.scheduleManagerName;

public class CreateTriggerHandler extends AbstractBlockingHandler<CreateTriggerRequest> {

    public CreateTriggerHandler(Vertx vertx, CheckAuth checkAuth) {
        super(CreateTriggerRequest.class, vertx, checkAuth);
    }

    @Override
    protected void validateRequest(CreateTriggerRequest request) {
        Validate.notNull(request, "request cannot be null");
        Validate.notNull(request.getTriggerKey(), "triggerKey cannot be null");
        Validate.notNull(request.getJobKey(), "jobKey cannot be null");
        Validate.notNull(request.getSchedule(), "schedule cannot be null");
    }

    @Override
    protected void handleAuthorized(HttpServerRequest httpRequest, CreateTriggerRequest request, HttpServerResponse response) {
        executeBlocking(() -> {
            Trigger trigger = buildTrigger(request);
            ScheduleManagerMBean manager = Utils.beanProxy(scheduleManagerName, ScheduleManagerMBean.class);

            return writeValue(CreateTriggerResponse.builder()
                    .triggerKey(Utils.keyEntry(trigger.getKey()))
                    .firstFireTime(manager.scheduleJob(trigger))
                    .build());
        })
                .onSuccess(result -> handleSuccess(result, "application/json", response))
                .onFailure(ex -> handleFailure("Error creating trigger", response, ex));
    }

    public static Trigger buildTrigger(CreateTriggerRequest request) {
        TriggerBuilder<Trigger> triggerBuilder = TriggerBuilder.newTrigger()
                .withIdentity(Utils.triggerKey(request.getTriggerKey()))
                .withDescription(request.getDescription())
                .withPriority(request.getPriority())
                .modifiedByCalendar(request.getCalendar())
                .forJob(Utils.jobKey(request.getJobKey()));
        Optional.ofNullable(request.getJobDataMap()).filter(map -> !map.isEmpty()).map(JobDataMap::new)
                .ifPresent(triggerBuilder::usingJobData);
        if (request.getStartAt() != null) {
            triggerBuilder.startAt(Date.from(request.getStartAt()));
        } else {
            triggerBuilder.startNow();
        }
        Optional.ofNullable(request.getEndAt()).map(Date::from).ifPresent(triggerBuilder::endAt);


        switch (request.getSchedule().getType()) {
            case SIMPLE: {
                SimpleScheduleBuilder schedule = SimpleScheduleBuilder.simpleSchedule();
                if (request.getSchedule().getInterval() == null) {
                    // No interval: fire once, at startAt. Quartz would fire a past one immediately.
                    if (request.getStartAt() != null && request.getStartAt().isBefore(Instant.now())) {
                        throw new IllegalArgumentException("startAt is in the past: " + request.getStartAt()
                                + " (omit startAt to fire now)");
                    }
                    schedule.withRepeatCount(0);
                } else {
                    schedule.withIntervalInMilliseconds(request.getSchedule().getInterval().toMillis());
                    Optional.ofNullable(request.getSchedule().getRepeatCount()).filter(i -> i > 0)
                            .map(schedule::withRepeatCount).orElseGet(schedule::repeatForever);
                }
                Optional.ofNullable(request.getSchedule().getMisfireInstruction()).ifPresent(instruction -> {
                    switch (instruction) {
                        case Trigger.MISFIRE_INSTRUCTION_IGNORE_MISFIRE_POLICY:
                            schedule.withMisfireHandlingInstructionIgnoreMisfires();
                            break;
                        case SimpleTrigger.MISFIRE_INSTRUCTION_FIRE_NOW:
                            schedule.withMisfireHandlingInstructionFireNow();
                            break;
                        case SimpleTrigger.MISFIRE_INSTRUCTION_RESCHEDULE_NEXT_WITH_EXISTING_COUNT:
                            schedule.withMisfireHandlingInstructionNextWithExistingCount();
                            break;
                        case SimpleTrigger.MISFIRE_INSTRUCTION_RESCHEDULE_NEXT_WITH_REMAINING_COUNT:
                            schedule.withMisfireHandlingInstructionNextWithRemainingCount();
                            break;
                        case SimpleTrigger.MISFIRE_INSTRUCTION_RESCHEDULE_NOW_WITH_EXISTING_REPEAT_COUNT:
                            schedule.withMisfireHandlingInstructionNowWithExistingCount();
                            break;
                        case SimpleTrigger.MISFIRE_INSTRUCTION_RESCHEDULE_NOW_WITH_REMAINING_REPEAT_COUNT:
                            schedule.withMisfireHandlingInstructionNowWithRemainingCount();
                            break;
                        default:
                            throw new IllegalArgumentException("Bad instruction value: " + instruction);
                    }
                });
                triggerBuilder.withSchedule(schedule);
                break;
            }
            case CALENDAR: {
                CalendarIntervalScheduleBuilder schedule = CalendarIntervalScheduleBuilder.calendarIntervalSchedule();
                Optional.ofNullable(request.getSchedule().getInterval())
                        .ifPresentOrElse(interval -> schedule.withInterval(Math.toIntExact(interval.toSeconds()), DateBuilder.IntervalUnit.SECOND), () -> {
                            switch (request.getSchedule().getIntervalType()) {
                                case DAYS:
                                    schedule.withIntervalInDays(request.getSchedule().getIntervalValue());
                                    break;
                                case WEEKS:
                                    schedule.withIntervalInWeeks(request.getSchedule().getIntervalValue());
                                    break;
                                case MONTHS:
                                    schedule.withIntervalInMonths(request.getSchedule().getIntervalValue());
                                    break;
                                case YEARS:
                                    schedule.withIntervalInYears(request.getSchedule().getIntervalValue());
                                    break;
                                default:
                                    throw new IllegalArgumentException("Invalid interval");
                            }
                        });
                Optional.ofNullable(request.getSchedule().getMisfireInstruction()).ifPresent(instruction -> {
                    switch (instruction) {
                        case Trigger.MISFIRE_INSTRUCTION_IGNORE_MISFIRE_POLICY:
                            schedule.withMisfireHandlingInstructionIgnoreMisfires();
                            break;
                        case CalendarIntervalTrigger.MISFIRE_INSTRUCTION_DO_NOTHING:
                            schedule.withMisfireHandlingInstructionDoNothing();
                            break;
                        case CalendarIntervalTrigger.MISFIRE_INSTRUCTION_FIRE_ONCE_NOW:
                            schedule.withMisfireHandlingInstructionFireAndProceed();
                            break;
                        default:
                            throw new IllegalArgumentException("Bad instruction");
                    }
                });
                Optional.ofNullable(request.getSchedule().getTimeZone()).map(TimeZone::getTimeZone)
                        .ifPresent(schedule::inTimeZone);
                Optional.ofNullable(request.getSchedule().getSkipDayIfHourDoesNotExist())
                        .ifPresent(schedule::skipDayIfHourDoesNotExist);
                Optional.ofNullable(request.getSchedule().getPreserveHourOfDayAcrossDaylightSavings())
                        .ifPresent(schedule::preserveHourOfDayAcrossDaylightSavings);
                triggerBuilder.withSchedule(schedule);
                break;
            }
            case CRON: {
                CronScheduleBuilder schedule = CronScheduleBuilder.cronSchedule(request.getSchedule().getCronExpression());
                Optional.ofNullable(request.getSchedule().getMisfireInstruction()).ifPresent(instruction -> {
                    switch (instruction) {
                        case Trigger.MISFIRE_INSTRUCTION_IGNORE_MISFIRE_POLICY:
                            schedule.withMisfireHandlingInstructionIgnoreMisfires();
                            break;
                        case CronTrigger.MISFIRE_INSTRUCTION_DO_NOTHING:
                            schedule.withMisfireHandlingInstructionDoNothing();
                            break;
                        case CronTrigger.MISFIRE_INSTRUCTION_FIRE_ONCE_NOW:
                            schedule.withMisfireHandlingInstructionFireAndProceed();
                            break;
                        default:
                            throw new IllegalArgumentException("Bad instruction");
                    }
                });
                Optional.ofNullable(request.getSchedule().getTimeZone()).map(TimeZone::getTimeZone)
                        .ifPresent(schedule::inTimeZone);
                triggerBuilder.withSchedule(schedule);
                break;
            }
            default:
                throw new IllegalArgumentException();
        }
        return triggerBuilder.build();
    }
}
