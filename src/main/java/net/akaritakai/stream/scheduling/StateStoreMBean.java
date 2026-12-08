package net.akaritakai.stream.scheduling;

import javax.management.ObjectName;
import java.util.Map;

public interface StateStoreMBean extends Map<String, Object> {
    SchedulerAttribute<ObjectName> KEY = SchedulerAttribute.instanceOf(StateStoreMBean.class.getName(), ObjectName.class);
}
