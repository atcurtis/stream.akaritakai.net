package net.akaritakai.stream.handler;

import io.vertx.codegen.annotations.Nullable;
import io.vertx.core.AsyncResult;
import io.vertx.core.Future;
import io.vertx.core.Handler;
import io.vertx.core.Promise;
import io.vertx.core.buffer.Buffer;
import io.vertx.core.streams.ReadStream;
import io.vertx.core.streams.WriteStream;

import java.util.concurrent.atomic.AtomicBoolean;

public class ChunkedContentChain {

    private final Buffer _content;
    private final Promise<ChunkedContentChain> _next = Promise.promise();
    private final Future<ChunkedContentChain> _future = _next.future();
    private final AtomicBoolean _ended;

    public ChunkedContentChain() {
        this(Buffer.buffer(), new AtomicBoolean());
    }

    private ChunkedContentChain(Buffer content, AtomicBoolean ended) {
        _content = content;
        _ended = ended;
    }

    private ChunkedContentChain createNext() {
        return new ChunkedContentChain(Buffer.buffer(), _ended);
    }

    public ReadStream<Buffer> readStream() {
        return new ChunkedReader(this);
    }

    public WriteStream<Buffer> writeStream() {
        return new ChunkedWriter(this);
    }

    public int sum() {
        int length = _content.length();
        if (length > 0 && _future.isComplete()) {
            length += _future.result().sum();
        }
        return length;
    }

    private static final class ChunkedReader implements ReadStream<Buffer> {

        private ChunkedContentChain _chunk;
        private @Nullable Handler<Void> _endHandler;
        private @Nullable Handler<Throwable> _exceptionHandler;
        private @Nullable Handler<Buffer> _handler;
        private long _demand;
        private int _offset;
        private boolean _ended;
        private boolean _waiting;

        ChunkedReader(ChunkedContentChain chunk) {
            _chunk = chunk;
        }

        @Override
        public ReadStream<Buffer> exceptionHandler(@Nullable Handler<Throwable> handler) {
            _exceptionHandler = handler;
            return this;
        }

        @Override
        public ReadStream<Buffer> handler(@Nullable Handler<Buffer> handler) {
            _handler = handler;
            return this;
        }

        @Override
        public ReadStream<Buffer> pause() {
            _demand = 0L;
            return this;
        }

        @Override
        public ReadStream<Buffer> resume() {
            if (!_waiting && !_ended) {
                return fetch(Long.MAX_VALUE);
            } else {
                _demand = Long.MAX_VALUE;
            }
            return this;
        }

        @Override
        public ReadStream<Buffer> fetch(long amount) {
            if (!_ended && amount > 0) {
                _demand += amount;
                if (_demand < 0) {
                    _demand = Long.MAX_VALUE;
                }
                while (_demand > 0) {
                    if (_chunk._content.length() == 0) {
                        _ended = true;
                        if (_endHandler != null) {
                            _endHandler.handle(null);
                        }
                        break;
                    }
                    int length = _chunk._content.length() - _offset;
                    if (length == 0) {
                        if (_chunk._future.isComplete()) {
                            _chunk = _chunk._future.result();
                            _offset = 0;
                            continue;
                        }
                        if (!_waiting) {
                            _waiting = true;
                            long waitingAmount = _demand;
                            pause();
                            _chunk._future.onSuccess(nextChunk -> {
                                _chunk = nextChunk;
                                _offset = 0;
                                _waiting = false;
                                fetch(waitingAmount);
                            });
                        }
                        break;
                    }
                    if (length > _demand) {
                        length = (int) _demand;
                    }
                    Buffer slice = _chunk._content.slice(_offset, _offset + length);
                    _demand -= slice.length();
                    if (_handler != null) {
                        _handler.handle(slice);
                    }
                }
            }
            return this;
        }

        @Override
        public ReadStream<Buffer> endHandler(@Nullable Handler<Void> endHandler) {
            _endHandler = endHandler;
            return this;
        }
    }

    private static final class ChunkedWriter implements WriteStream<Buffer> {

        private ChunkedContentChain _chunk;

        ChunkedWriter(ChunkedContentChain chunk) {
            _chunk = chunk;
        }

        @Override
        public WriteStream<Buffer> exceptionHandler(@Nullable Handler<Throwable> handler) {
            return this;
        }

        @Override
        public Future<Void> write(Buffer data) {
            ChunkedContentChain chain = _chunk.createNext();
            chain._content.appendBuffer(data);
            if (chain._content.length() > 0) {
                while (!_chunk._next.tryComplete(chain)) {
                    _chunk = _chunk._future.result();
                }
            }
            return Future.succeededFuture();
        }

        @Override
        public void write(Buffer data, Handler<AsyncResult<Void>> handler) {
            handler.handle(write(data));
        }

        @Override
        public void end(Handler<AsyncResult<Void>> handler) {
            if (!_chunk._ended.get()) {
                ChunkedContentChain chain = new ChunkedContentChain(Buffer.buffer(new byte[0]), _chunk._ended);
                chain._next.complete(chain);

                if (chain._content.length() > 0) {
                    while (!_chunk._next.tryComplete(chain)) {
                        _chunk = _chunk._future.result();
                    }
                    chain._ended.set(true);
                }
            }
            handler.handle(Future.succeededFuture());
        }

        @Override
        public WriteStream<Buffer> setWriteQueueMaxSize(int maxSize) {
            return this;
        }

        @Override
        public boolean writeQueueFull() {
            return false;
        }

        @Override
        public WriteStream<Buffer> drainHandler(@Nullable Handler<Void> handler) {
            return this;
        }
    }
}
