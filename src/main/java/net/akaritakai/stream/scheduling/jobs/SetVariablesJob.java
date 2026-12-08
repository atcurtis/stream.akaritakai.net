package net.akaritakai.stream.scheduling.jobs;

import net.akaritakai.stream.scheduling.StateStoreMBean;
import net.akaritakai.stream.scheduling.Utils;
import net.akaritakai.stream.scheduling.VariableCodec;
import org.quartz.DisallowConcurrentExecution;
import org.quartz.JobExecutionContext;

import javax.management.ObjectName;
import java.util.Map;

import static net.akaritakai.stream.config.GlobalNames.stateStoreName;

/**
 * Copies its job data into the variable store. A value of {@value #DELETE} removes the variable.
 * A number or boolean variable keeps its type when the new text is a valid value of that type;
 * otherwise the value is stored as a string.
 * Runs one at a time, so changes that were missed while the server was down are applied in order.
 */
@DisallowConcurrentExecution
public class SetVariablesJob extends AbstractJob {
    /** What the job does and the job data it reads; shown on the dashboard. */
    public static final String DESCRIPTION = "Sets variables: each job data key is a variable name and its value the new value."
            + " The value __delete__ removes the variable instead. A number or boolean variable keeps"
            + " its type when the new value fits it.";

    public static final String DELETE = "__delete__";

    public static void apply(Map<String, Object> state, Map<String, ?> data) {
        data.forEach((name, value) -> {
            if (DELETE.equals(value)) {
                state.remove(name);
            } else {
                state.put(name, keepType(state.get(name), String.valueOf(value)));
            }
        });
    }

    private static Object keepType(Object current, String text) {
        String type = current instanceof Boolean ? VariableCodec.BOOLEAN
                : current instanceof Number ? VariableCodec.NUMBER : null;
        if (type == null) {
            return text;
        }
        try {
            return VariableCodec.encode(type, text);
        } catch (IllegalArgumentException e) {
            return text;
        }
    }

    @Override
    protected void execute0(JobExecutionContext context) throws Exception {
        ObjectName name = Utils.get(context.getScheduler(), StateStoreMBean.KEY);
        StateStoreMBean state = Utils.beanProxy(name != null ? name : stateStoreName, StateStoreMBean.class);
        apply(state, context.getMergedJobDataMap().getWrappedMap());
    }
}
