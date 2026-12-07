package net.akaritakai.stream.scheduling;

import java.io.IOException;
import java.io.Writer;

public class TermWriter extends Writer {

    private final StringBuilder buf = new StringBuilder();
    private int writerPosition;
    private boolean bell;
    private int x;
    private int y;
    private char[] escape;
    private int escapePos;


    private void writeCh(char ch) {
        switch (ch) {
            case '\007':
                bell = true;
                return;
            case '\010':
                if (buf.charAt(writerPosition - 1) != '\012') {
                    writerPosition--;
                    x--;
                }
                return;
            case '\011':
                // HT
                return;
            case '\012':
                buf.append("\n");
                writerPosition = buf.length();
                x = 0;
                y++;
                return;
            case '\013':
                return;
            case '\014':
                buf.setLength(0);
                writerPosition = 0;
                x = 0;
                y = 0;
                return;
            case '\015':
                writerPosition = buf.lastIndexOf("\n") + 1;
                x = 0;
                return;
            case '\033':
                escapePos = 0;
                escape = new char[128];
                escape[escapePos++] = '\033';
                return;
            case '\177':
                return;
            default:
                if (writerPosition == buf.length()) {
                    buf.append(ch);
                    writerPosition++;
                    x++;
                } else {
                    buf.setCharAt(writerPosition++, ch);
                    x++;
                }
        }
    }

    private void left() {
        if (x > 0) {
            writerPosition--;
            x--;
        }
    }

    private void right() {
        if (writerPosition < buf.length()) {
            if (buf.charAt(writerPosition) == '\n') {
                buf.insert(writerPosition, ' ');
            }
        } else {
            buf.append(' ');
        }
        writerPosition++;
        x++;
    }
    private void down() {
        int oldX = x;
        int p = 0;
    }

    @Override
    public void write(char[] cbuf, int off, int len) throws IOException {
        if ((off < 0) || (off > cbuf.length) || (len < 0) ||
                ((off + len) > cbuf.length) || ((off + len) < 0)) {
            throw new IndexOutOfBoundsException();
        } else if (len == 0) {
            return;
        }
        for (int i = off, end = off + len; i < end; i++) {
            if (escape != null) {
                if (escapePos == 1 && cbuf[i] != '[') {
                    switch (cbuf[i]) {
                        case '<':
                        case '=':
                        case '>':
                        case 'F':
                        case 'G':
                            break;
                        case 'A':
                            //up();
                            break;
                        case 'B':
                            down();
                            break;
                        case 'C':
                            right();
                            break;
                        case 'D':
                            left();
                            break;
                        case 'H':
                        case 'I':
                            break;
                        case 'K':
                            while (writerPosition < buf.length() && buf.charAt(writerPosition) != '\n') {
                                buf.deleteCharAt(writerPosition);
                            }
                            break;
                        case 'J':
                            buf.setLength(writerPosition);
                            break;
                        default:
                            writeCh('^');
                            writeCh('[');
                    }
                    escape = null;
                } else {
                    escape[escapePos++] = cbuf[i];
                    if (escapePos > 2) {
                        switch (cbuf[i]) {
                            case 'h':
                            case 'l':
                            case 'm':
                            case 'g':
                            case 'c':
                            case 'y':
                            case 'q':
                                escape = null;
                                continue;
                            case 'A':
                            case 'B':
                            case 'C':
                            case 'D':
                            case 'H':
                            case 'f':
                            case 'K':
                            case 'J':
                        }
                    }
                    continue;
                }
            }
            writeCh(cbuf[i]);
        }
        buf.append(cbuf, off, len);
    }

    @Override
    public void flush() throws IOException {

    }

    @Override
    public void close() throws IOException {

    }
}
