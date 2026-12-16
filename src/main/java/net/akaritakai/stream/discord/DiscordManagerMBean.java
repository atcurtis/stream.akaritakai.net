package net.akaritakai.stream.discord;

import net.akaritakai.stream.scheduling.SchedulerAttribute;

import javax.management.ObjectName;

/** Posts messages to Discord; scripts reach it as {@code discord}. */
public interface DiscordManagerMBean {
    SchedulerAttribute<ObjectName> KEY = SchedulerAttribute.instanceOf(DiscordManagerMBean.class.getName(), ObjectName.class);

    /**
     * Posts content as a message. Returns true once Discord accepts it, or false, with a warning logged, when
     * no webhook is configured. Throws when the content is empty or too long, or when Discord can't be
     * reached or rejects the message; a rate limit is waited out and retried once.
     */
    boolean post(String content);

    /** Whether a webhook is configured, so that posts are sent. */
    boolean isConfigured();
}
