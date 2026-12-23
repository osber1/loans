package io.osvaldas.notifications.domain.emails;

import static java.util.function.Predicate.not;
import static java.util.regex.Pattern.CASE_INSENSITIVE;
import static java.util.regex.Pattern.UNICODE_CASE;
import static java.util.regex.Pattern.UNICODE_CHARACTER_CLASS;
import static java.util.stream.Collectors.joining;

import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Stands in for an exception that may quote the receiver's address: prints the same type, reason and stack trace, with the
 * address masked.
 */
final class MaskedException extends RuntimeException {

    private static final String MASK = "***";

    private static final String ANY_EMAIL = "[^\\s<>\"'`]+@[^\\s<>\"'`]+";

    private MaskedException(Throwable original, Pattern address) {
        super(address.matcher(original.toString()).replaceAll(MASK), mask(original.getCause(), address));
        setStackTrace(original.getStackTrace());
        for (Throwable suppressed : original.getSuppressed()) {
            addSuppressed(mask(suppressed, address));
        }
    }

    static MaskedException of(Throwable original, String receiverEmail) {
        return new MaskedException(original, addressPattern(receiverEmail));
    }

    @Override
    public String toString() {
        return getMessage();
    }

    private static MaskedException mask(Throwable original, Pattern address) {
        return original == null ? null : new MaskedException(original, address);
    }

    private static Pattern addressPattern(String receiverEmail) {
        String receiver = receiverEmail == null ? "" : receiverEmail.strip();
        // An invalid address may not look like an email, and mail servers may quote only the part before the @
        String literals = Stream.of(receiver, receiver.split("@", 2)[0])
            .filter(not(String::isBlank))
            .map(Pattern::quote)
            .collect(joining("|"));
        // The boundaries keep a receiver such as mail@example.com from masking the package names
        String regex = literals.isEmpty() ? ANY_EMAIL : "(?<![\\w.])(?:%s)(?!\\w|\\.\\w)|%s".formatted(literals, ANY_EMAIL);
        return Pattern.compile(regex, CASE_INSENSITIVE | UNICODE_CASE | UNICODE_CHARACTER_CLASS);
    }
}
