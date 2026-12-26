package game.play;

import java.time.Duration;
import java.util.Optional;
import java.util.UUID;

import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Component;
import org.springframework.web.util.WebUtils;

import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/** A guest is a random id in a cookie that scripts cannot read. It holds no personal data. */
@Component
class Guests {

	static final String COOKIE = "guest";

	private final Attempts attempts;

	Guests(Attempts attempts) {
		this.attempts = attempts;
	}

	/** The guest behind this request, if the cookie is one we issued. */
	Optional<UUID> find(HttpServletRequest request) {
		Cookie cookie = WebUtils.getCookie(request, COOKIE);
		if (cookie == null) {
			return Optional.empty();
		}
		try {
			return Optional.of(UUID.fromString(cookie.getValue())).filter(attempts::guestExists);
		}
		catch (IllegalArgumentException notAnId) {
			return Optional.empty();
		}
	}

	/** Creates a guest the first time someone plays, so opening the page alone leaves no row behind. */
	UUID findOrCreate(HttpServletRequest request, HttpServletResponse response) {
		return find(request).orElseGet(() -> {
			UUID guest = attempts.newGuest();
			ResponseCookie cookie = ResponseCookie.from(COOKIE, guest.toString())
				.httpOnly(true)
				.secure(request.isSecure())
				.sameSite("Lax")
				.path("/")
				.maxAge(Duration.ofDays(365))
				.build();
			response.addHeader(HttpHeaders.SET_COOKIE, cookie.toString());
			return guest;
		});
	}
}
