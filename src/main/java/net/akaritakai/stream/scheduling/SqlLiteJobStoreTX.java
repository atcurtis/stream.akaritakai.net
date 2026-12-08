package net.akaritakai.stream.scheduling;

import net.akaritakai.stream.scheduling.jobs.SetVariablesJob;
import org.quartz.JobDetail;
import org.quartz.JobPersistenceException;
import org.quartz.Trigger;
import org.quartz.impl.jdbcjobstore.AttributeRestoringConnectionInvocationHandler;
import org.quartz.impl.jdbcjobstore.JobStoreTX;
import org.quartz.spi.OperableTrigger;

import java.lang.reflect.Proxy;
import java.sql.Connection;

public class SqlLiteJobStoreTX extends JobStoreTX {
    /**
     * Wrap the given <code>Connection</code> in a Proxy such that attributes
     * that might be set will be restored before the connection is closed
     * (and potentially restored to a pool).
     */
    protected Connection getAttributeRestoringConnection(Connection conn) {
        return (Connection) Proxy.newProxyInstance(
                Connection.class.getClassLoader(),
                new Class[]{Connection.class},
                new AttributeRestoringConnectionInvocationHandler(conn));

    }

    /**
     * Every trigger of a {@link SetVariablesJob} ignores the misfire policy, however it was created
     * (dashboard, API or script): with the job's one-at-a-time execution, changes missed while the
     * server was down are then applied late, in scheduled order.
     */
    @Override
    protected void storeTrigger(Connection conn, OperableTrigger newTrigger, JobDetail job, boolean replaceExisting,
                                String state, boolean forceState, boolean recovering) throws JobPersistenceException {
        JobDetail detail = job != null ? job : retrieveJob(conn, newTrigger.getJobKey());
        if (detail != null && SetVariablesJob.class.isAssignableFrom(detail.getJobClass())) {
            newTrigger.setMisfireInstruction(Trigger.MISFIRE_INSTRUCTION_IGNORE_MISFIRE_POLICY);
        }
        super.storeTrigger(conn, newTrigger, job, replaceExisting, state, forceState, recovering);
    }
}
