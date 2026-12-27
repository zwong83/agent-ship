package agentship.platform.web;

import jakarta.servlet.http.HttpServletRequest;

public final class SessionCookie {
    public static final String NAME = "agentship_session";

    private SessionCookie() {}

    public static String read(HttpServletRequest request) {
        if (request.getCookies() == null) return null;
        for (var cookie : request.getCookies()) {
            if (NAME.equals(cookie.getName())) return cookie.getValue();
        }
        return null;
    }
}
