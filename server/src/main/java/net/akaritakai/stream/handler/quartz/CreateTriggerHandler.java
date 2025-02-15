package net.akaritakai.stream.handler.quartz;

import io.vertx.core.http.HttpServerRequest;
import io.vertx.core.http.HttpServerResponse;
import net.akaritakai.stream.CheckAuth;
import net.akaritakai.stream.handler.AbstractHandler;
import net.akaritakai.stream.models.quartz.KeyEntry;
import net.akaritakai.stream.models.quartz.request.CreateTriggerRequest;
import net.akaritakai.stream.models.quartz.response.CreateTriggerResponse;
import org.apache.commons.lang3.Validate;
import org.quartz.*;

import java.util.Date;
import java.util.Optional;
import java.util.TimeZone;

public class CreateTriggerHandler extends AbstractHandler<CreateTriggerRequest> {

    private final Scheduler _scheduler;

    public CreateTriggerHandler(Scheduler scheduler, CheckAuth checkAuth) {
        super(CreateTriggerRequest.class, checkAuth);
        _scheduler = scheduler;
    }

    @Override
    protected void validateRequest(CreateTriggerRequest request) {
        Validate.notNull(request, "request cannot be null");
    }

    @Override
    protected void handleAuthorized(HttpServerRequest httpRequest, CreateTriggerRequest request, HttpServerResponse response) {
        try {
            TriggerBuilder<Trigger> triggerBuilder = TriggerBuilder.newTrigger()
                    .withIdentity(request.getTriggerKey().toTriggerKey())
                    .withDescription(request.getDescription())
                    .withPriority(request.getPriority())
                    .modifiedByCalendar(request.getCalendar())
                    .forJob(request.getJobKey().toJobKey());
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
                    SimpleScheduleBuilder schedule = SimpleScheduleBuilder.simpleSchedule()
                            .withIntervalInMilliseconds(request.getSchedule().getInterval().toMillis());
                    Optional.ofNullable(request.getSchedule().getRepeatCount()).filter(i -> i > 0)
                            .map(schedule::withRepeatCount).orElseGet(schedule::repeatForever);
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
                            .ifPresentOrElse(interval -> schedule.withInterval(interval.toMillisPart(), DateBuilder.IntervalUnit.MILLISECOND), () -> {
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

            Trigger trigger = triggerBuilder.build();
            Date date = _scheduler.scheduleJob(trigger);

            CreateTriggerResponse triggerResponse = CreateTriggerResponse.builder()
                    .triggerKey(KeyEntry.fromTriggerKey(trigger.getKey()))
                    .firstFireTime(date.toInstant())
                    .build();

            handleSuccess(OBJECT_MAPPER.writeValueAsString(triggerResponse), "application/json", response);
        } catch (Exception e) {
            handleFailure("Error exiting standby", response, e);
        }
    }

}
