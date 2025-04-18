package net.akaritakai.stream.misc;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.ClosedChannelException;
import java.nio.channels.FileChannel;
import java.nio.channels.ReadableByteChannel;
import java.nio.channels.SeekableByteChannel;

public class ReReadableByteChannel implements ReadableByteChannel {

    private SeekableByteChannel _channel;
    private long _position;

    public ReReadableByteChannel(SeekableByteChannel ch) {
        _channel = ch;
    }


    @Override
    public int read(ByteBuffer dst) throws IOException {
        SeekableByteChannel ch = _channel;
        if (ch == null) {
            throw new ClosedChannelException();
        }
        if (ch instanceof FileChannel fc) {
            int read = fc.read(dst, _position);
            _position += Math.max(0, read);
            return read;
        } else {
            synchronized (ch) {
                ch.position(_position);
                try {
                    return ch.read(dst);
                } finally {
                    _position = ch.position();
                }
            }
        }
    }

    @Override
    public boolean isOpen() {
        SeekableByteChannel ch = _channel;
        return ch != null && ch.isOpen();
    }

    @Override
    public void close() throws IOException {
        if (_channel == null) {
            throw new ClosedChannelException();
        }
        _channel = null;
    }
}
