package net.akaritakai.stream.config;

import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import com.fasterxml.jackson.databind.annotation.JsonPOJOBuilder;
import lombok.Builder;
import lombok.ToString;
import lombok.Value;

import java.util.List;
import java.util.Map;


@Value
@Builder
@JsonDeserialize(builder = ConfigData.ConfigDataBuilder.class)
public class ConfigData {
  boolean development;
  @ToString.Exclude
  String apiKey;
  String livePlaylistUrl;
  int port;
  int sslPort;
  String bind;
  // Address for the https server; missing means bind's
  String bindSsl;

  // PEM files with the https server's certificate (followed by any intermediate certificates) and its unencrypted
  // private key. Set both or neither; with neither, the server generates a self-signed certificate
  String sslCertFile;
  String sslKeyFile;

  @ToString.Exclude
  String discordToken;

  // Production mode S3 client settings (where to fetch metadata/media)
  boolean awsDirectory;
  String awsRegion;
  @ToString.Exclude
  String awsAccessKey;
  @ToString.Exclude
  String awsSecretKey;
  String awsBucketName;

  // Development mode local file client settings (where to fetch webroot/metadata/media)
  String webRootDir;
  String mediaRootDir;

  Map<String, String> mediaProxy;
  String proxyHost;
  int proxyPort;
  int proxyReadAhead;

  // Enable logging request info
  boolean logRequestInfo;

  String emojisFile;

  String[] fortuneFiles;

  // Sites scripts may fetch() from, and fetch's limits; missing means scripts may fetch nothing
  ScriptFetchConfig scriptFetch;

  // Addresses of the reverse proxies in front of the server (addresses, ranges such as 10.0.0.0/8, or hostnames
  // looked up at startup), whose X-Forwarded-For is followed to find the client; missing means 127.0.0.1 and ::1,
  // and an empty list means there is no proxy
  List<String> trustedProxies;

  // Text for the web pages' placeholders, such as viewerTitle and dashboardTitle; missing means the pages' defaults
  Map<String, String> pageText;

  // How many jobs the scheduler runs at once; missing or less than 4 means 4
  Integer schedulerThreads;

  // Discord webhook scripts' discord.post sends to; missing means posts are only logged. Secret: never log it
  @ToString.Exclude
  String discordWebhookUrl;

  @JsonPOJOBuilder(withPrefix = "")
  public static class ConfigDataBuilder {
  }
}
