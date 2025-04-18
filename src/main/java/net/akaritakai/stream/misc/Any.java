package net.akaritakai.stream.misc;

import com.fasterxml.jackson.databind.ObjectMapper;
import de.undercouch.bson4jackson.BsonFactory;

import java.io.*;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Supplier;

public final class Any<T> implements Supplier<T>, Consumer<T>, Serializable {

    private transient T _value;

    public Any(T value) {
        _value = value;
    }

    public Any() {
        this(null);
    }

    @Serial
    private void writeObject(ObjectOutputStream oos) throws IOException {
        if (_value == null) {
            oos.writeUTF("null");
        } else {
            oos.writeUTF(_value.getClass().getName());
            ObjectMapper mapper = new ObjectMapper(new BsonFactory());
            mapper.writeValue(new OutputStream() {
                @Override
                public void write(int b) throws IOException {
                    oos.write(b);
                }

                @Override
                public void write(byte[] b, int off, int len) throws IOException {
                    oos.write(b, off, len);
                }
            }, _value);
        }
    }

    @Serial
    private void readObject(ObjectInputStream ois) throws IOException {
        String className = ois.readUTF();
        if (!"null".equals(className)) {
            Class<T> clazz = null;
            try {
                //noinspection unchecked
                clazz = (Class<T>) Class.forName(className);
            } catch (ClassNotFoundException e) {
                throw new IOException(e);
            }
            ObjectMapper mapper = new ObjectMapper(new BsonFactory());
            _value = mapper.readValue(new InputStream() {
                @Override
                public int read() throws IOException {
                    return ois.read();
                }

                @Override
                public int read(byte[] b, int off, int len) throws IOException {
                    return ois.read(b, off, len);
                }

                @Override
                public int available() throws IOException {
                    return ois.available();
                }
            }, clazz);
        } else {
            _value = null;
        }
    }

    @Override
    public T get() {
        return _value;
    }

    @Override
    public void accept(T t) {
        _value = t;
    }

    @Override
    public boolean equals(Object object) {
        if (object == null || getClass() != object.getClass()) return false;
        Any<?> any = (Any<?>) object;
        return Objects.equals(_value, any._value);
    }

    @Override
    public int hashCode() {
        return Objects.hashCode(_value);
    }

    @Override
    public String toString() {
        return String.valueOf(_value);
    }
}
