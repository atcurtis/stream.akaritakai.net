package net.akaritakai.stream.live;

import io.lindstrom.m3u8.model.MasterPlaylist;
import io.lindstrom.m3u8.parser.MasterPlaylistParser;
import io.lindstrom.m3u8.parser.ParsingMode;

import java.net.URI;
import java.util.Iterator;
import java.util.Objects;

public class HLSFetcher implements Iterable<HLSSegment> {

    private final URI uri;

    public HLSFetcher(URI uri) {
        this.uri = Objects.requireNonNull(uri);
    }

    @Override
    public Iterator<HLSSegment> iterator() {

        MasterPlaylistParser masterPlaylistParser = new MasterPlaylistParser(ParsingMode.LENIENT);
        MasterPlaylist masterPlaylist = masterPlaylistParser.readPlaylist(uri.toURL().openStream());

        masterPlaylist.

        return null;
    }
}
