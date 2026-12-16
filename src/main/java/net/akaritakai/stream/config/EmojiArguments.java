package net.akaritakai.stream.config;

import net.sourceforge.argparse4j.inf.Argument;
import net.sourceforge.argparse4j.inf.ArgumentParser;
import net.sourceforge.argparse4j.inf.ArgumentParserException;

import java.net.MalformedURLException;
import java.net.URL;
import java.util.function.Consumer;
import java.util.regex.Pattern;

/** What a custom emoji's name and address must look like to work in chat. */
public final class EmojiArguments {
    // Chat looks for emoji among the words of a message, so a name with a space would never be found
    private static final Pattern NAME = Pattern.compile(":[^\\s:]\\S*:");

    private EmojiArguments() {
    }

    /** Throws an IllegalArgumentException that says what is wrong, unless name is like :wave:. */
    public static void checkName(String name) {
        if (name == null || !NAME.matcher(name).matches()) {
            throw new IllegalArgumentException("an emoji's name is one word between colons, such as :wave:");
        }
    }

    /** Throws an IllegalArgumentException that says what is wrong, unless url is an http or https address. */
    public static void checkUrl(String url) {
        try {
            URL address = new URL(url);
            if (!address.getHost().isEmpty()
                    && ("http".equals(address.getProtocol()) || "https".equals(address.getProtocol()))) {
                return;
            }
        } catch (MalformedURLException e) {
            // reported below
        }
        throw new IllegalArgumentException(
                "an emoji's picture needs a full web address, such as https://example.com/wave.png");
    }

    /** The name argument: adds the colons if they were left out. */
    public static String name(ArgumentParser parser, Argument arg, String value) throws ArgumentParserException {
        return checked(parser, arg, ":" + value.replaceAll("^:|:$", "") + ":", EmojiArguments::checkName);
    }

    public static String url(ArgumentParser parser, Argument arg, String value) throws ArgumentParserException {
        return checked(parser, arg, value, EmojiArguments::checkUrl);
    }

    private static String checked(ArgumentParser parser, Argument arg, String value,
                                  Consumer<String> check) throws ArgumentParserException {
        try {
            check.accept(value);
            return value;
        } catch (IllegalArgumentException e) {
            throw new ArgumentParserException(e.getMessage(), e, parser, arg);
        }
    }
}
