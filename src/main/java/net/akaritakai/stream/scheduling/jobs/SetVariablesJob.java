package net.akaritakai.stream.scheduling.jobs;

import net.akaritakai.stream.scheduling.StateStoreMBean;
import net.akaritakai.stream.scheduling.Utils;
import org.quartz.DisallowConcurrentExecution;
import org.quartz.JobExecutionContext;

import javax.management.ObjectName;
import java.util.Map;

import static net.akaritakai.stream.config.GlobalNames.stateStoreName;

/**
 * Copies its job data into the variable store. A value of {@value #DELETE} removes the variable.
 * Runs one at a time, so changes that were missed while the server was down are applied in order.
 */
@DisallowConcurrentExecution
public class SetVariablesJob extends AbstractJob {
    public static final String DELETE = "__delete__";

    public static void apply(Map<String, Object> state, Map<String, ?> data) {
        data.forEach((name, value) -> {
            if (DELETE.equals(value)) {
                state.remove(name);
            } else {
                state.put(name, String.valueOf(value));
            }
        });
    }

    @Override
    protected void execute0(JobExecutionContext context) throws Exception {
        ObjectName name = Utils.get(context.getScheduler(), StateStoreMBean.KEY);
        StateStoreMBean state = Utils.beanProxy(name != null ? name : stateStoreName, StateStoreMBean.class);
        apply(state, context.getMergedJobDataMap().getWrappedMap());
    }
}
