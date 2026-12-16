package net.akaritakai.stream.chat;

import java.io.File;
import java.util.List;

public interface FortuneStoreMBean {
    boolean removeFile(File file);
    boolean addFile(File file);
    /** The lines of a random saying; empty if the files have none. */
    List<String> randomFortune();
}
