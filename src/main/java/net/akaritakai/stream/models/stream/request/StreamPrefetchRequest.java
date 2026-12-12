package net.akaritakai.stream.models.stream.request;

import java.time.Duration;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonInclude.Include;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import com.fasterxml.jackson.databind.annotation.JsonPOJOBuilder;
import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import lombok.Builder;
import lombok.ToString;
import lombok.Value;
import net.akaritakai.stream.json.DurationToNumberConverter;
import net.akaritakai.stream.json.NumberToDurationConverter;


/**
 * Asks for a stream's opening segments to be fetched ahead of its start, to seed the proxy cache.
 */
@Value
@Builder
@JsonDeserialize(builder = StreamPrefetchRequest.StreamPrefetchRequestBuilder.class)
public class StreamPrefetchRequest {
  @ToString.Exclude String key;
  @JsonInclude(Include.NON_NULL) String name;
  /** Where playback will start in the media; null for the beginning. */
  @JsonInclude(Include.NON_NULL) @JsonSerialize(converter = DurationToNumberConverter.class) Duration seekTime;

  @JsonPOJOBuilder(withPrefix = "")
  public static class StreamPrefetchRequestBuilder implements StreamPrefetchRequestBuilderMixin {
  }

  private interface StreamPrefetchRequestBuilderMixin {
    @JsonDeserialize(converter = NumberToDurationConverter.class)
    StreamPrefetchRequestBuilder seekTime(Duration seekTime);
  }
}
