package agentship.platform.identity.application.service.impl;

import agentship.platform.web.exception.ApiException;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
final class PasswordPolicy {
    private static final Pattern SYMBOL = Pattern.compile("[\\p{P}\\p{S}]");
    private static final Pattern COMMON = Pattern.compile(
            "(?:password|qwerty|letmein|welcome|admin|1234567890)[0-9!@#$%]*|(.{1,5})\\1+");
    private final Set<String> denied = new HashSet<>();

    PasswordPolicy(@Value("${agentship.password-denylist}") String file) throws IOException {
        try (var stream = Objects.requireNonNull(getClass().getResourceAsStream(
                     "/com/nulabinc/zxcvbn/matchers/dictionaries/passwords.txt"));
             var reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
            reader.lines().map(String::trim).forEach(denied::add);
        }
        if (!file.isBlank()) {
            try (var lines = Files.lines(Path.of(file))) {
                lines.map(value -> value.toLowerCase(Locale.ROOT)).forEach(denied::add);
            }
        }
    }

    static boolean bounded(String value) {
        return value != null && !value.isEmpty() && value.length() <= 256
                && value.indexOf(0) < 0 && value.codePointCount(0, value.length()) <= 128;
    }

    void validate(String raw, String confirm) {
        if (!bounded(raw) || raw.codePointCount(0, raw.length()) < 8
                || raw.codePoints().noneMatch(c -> Character.getType(c) == Character.LOWERCASE_LETTER)
                || raw.codePoints().noneMatch(c -> Character.getType(c) == Character.UPPERCASE_LETTER)
                || raw.codePoints().noneMatch(Character::isDigit) || !SYMBOL.matcher(raw).find()) {
            throw new ApiException(400, "PASSWORD_RULES", "Use 8–128 characters with lowercase, uppercase, a number and a symbol.");
        }
        if (!raw.equals(confirm)) throw new ApiException(400, "PASSWORD_MISMATCH", "Passwords do not match.");
        String lower = raw.toLowerCase(Locale.ROOT);
        if (denied.contains(lower) || COMMON.matcher(lower).matches()) {
            throw new ApiException(400, "COMMON_PASSWORD", "Choose a less common password.");
        }
    }
}
