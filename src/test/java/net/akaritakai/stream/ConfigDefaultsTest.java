package net.akaritakai.stream;

import net.akaritakai.stream.config.ConfigData;
import net.akaritakai.stream.config.Options;
import org.junit.Test;
import org.junit.experimental.categories.Category;

import static org.junit.Assert.*;

@Category(UnitTests.class)
public class ConfigDefaultsTest {
    private static Options options(ConfigData config) {
        Options opt = new Options();
        opt.config = config;
        return opt;
    }

    @Test
    public void portsComeFromTheConfigFile() {
        Options opt = options(ConfigData.builder().port(18080).sslPort(18443).build());
        Main.applyConfigDefaults(opt);
        assertEquals(Integer.valueOf(18080), opt.port);
        assertEquals(Integer.valueOf(18443), opt.sslPort);
    }

    @Test
    public void commandLinePortsOverrideTheConfigFile() {
        Options opt = options(ConfigData.builder().port(18080).sslPort(18443).build());
        opt.port = 9080;
        opt.sslPort = 9443;
        Main.applyConfigDefaults(opt);
        assertEquals(Integer.valueOf(9080), opt.port);
        assertEquals(Integer.valueOf(9443), opt.sslPort);
    }

    @Test
    public void sslPortDefaultsTo8443WhenNeitherSetsIt() {
        Options opt = options(ConfigData.builder().port(18080).build());
        Main.applyConfigDefaults(opt);
        assertEquals(Integer.valueOf(8443), opt.sslPort);
    }

    @Test
    public void noConfigFileStillGetsTheDefaultSslPort() {
        Options opt = new Options();
        Main.applyConfigDefaults(opt);
        assertNotNull(opt.config);
        assertEquals(Integer.valueOf(8443), opt.sslPort);
    }

    @Test
    public void aNegativeSslPortInTheConfigFileTurnsHttpsOff() {
        Options opt = options(ConfigData.builder().port(18080).sslPort(-1).build());
        Main.applyConfigDefaults(opt);
        assertFalse(opt.isSslEnabled());
    }

    @Test
    public void aNegativeSslPortOnTheCommandLineTurnsHttpsOff() {
        Options opt = options(ConfigData.builder().port(18080).sslPort(18443).build());
        opt.sslPort = -1;
        Main.applyConfigDefaults(opt);
        assertFalse(opt.isSslEnabled());
    }

    @Test
    public void bothServersListenOnEveryAddressByDefault() {
        ConfigData config = ConfigData.builder().bind(" ").bindSsl("").build();
        assertEquals("0.0.0.0", Main.bindAddress(config));
        assertEquals("0.0.0.0", Main.sslBindAddress(config));
    }

    @Test
    public void httpsListensWhereHttpDoesUnlessBindSslIsSet() {
        assertEquals("127.0.0.1", Main.sslBindAddress(ConfigData.builder().bind("127.0.0.1").build()));
        ConfigData config = ConfigData.builder().bind("127.0.0.1").bindSsl("192.0.2.1").build();
        assertEquals("127.0.0.1", Main.bindAddress(config));
        assertEquals("192.0.2.1", Main.sslBindAddress(config));
    }

    @Test
    public void theWebPagesAreServedUnlessAnotherFolderIsNamed() {
        assertEquals("/webroot", Main.webRoot(ConfigData.builder().build()));
        // An empty one would serve everything on the class path
        assertEquals("/webroot", Main.webRoot(ConfigData.builder().webRootDir(" ").build()));
        assertEquals("/none", Main.webRoot(ConfigData.builder().webRootDir("/none").build()));
    }

    @Test
    public void mediaRootDirIsNeededUnlessFilmsAreListedInS3() {
        assertTrue(Main.isMediaRootDirMissing(ConfigData.builder().build()));
        assertFalse(Main.isMediaRootDirMissing(ConfigData.builder().mediaRootDir("media").build()));
        assertFalse(Main.isMediaRootDirMissing(ConfigData.builder().awsDirectory(true).build()));
        // Development mode reads films from the folder even then
        assertTrue(Main.isMediaRootDirMissing(ConfigData.builder().awsDirectory(true).development(true).build()));
    }

    @Test
    public void httpsIsOnByDefault() {
        Options opt = options(ConfigData.builder().port(18080).build());
        Main.applyConfigDefaults(opt);
        assertTrue(opt.isSslEnabled());
    }
}
