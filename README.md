Foo Bar
=======

See the [user's guide](docs/userguide/README.md) for how to watch, host, schedule and script streams.


Build Instructions
------------------

    export JAVA_HOME=/usr/lib/jvm/java-25-openjdk-amd64
    export PATH=$JAVA_HOME/bin:$PATH
    mvn clean package

(note, bin packages are currently broken. Will investigate)

Runtime Dependencies
--------------------
The `JAVA_HOME` environment variable should point to a Java 25 JRE or JDK.

Credits
-------
Original author repo from which this fork was created: https://github.com/akaritakai/stream.akaritakai.net
