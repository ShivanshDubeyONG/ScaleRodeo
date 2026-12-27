package game.play;

import java.time.Duration;
import java.util.Optional;
import java.util.UUID;

import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.util.WebUtils;

import game.play.Players.Player;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Whose progress a request is about: the guest owned by the account that is signed in, or else the guest in the cookie.
 * A guest is a random id in a cookie that scripts cannot read. It holds no personal data.
 */
@Component
class Guests {

	static final String COOKIE = "guest";

	static class SignInNeeded extends RuntimeException {
	}

	private final Attempts attempts;

	Guests(Attempts attempts) {
		this.attempts = attempts;
	}

	static Optional<Player> signedIn() {
		Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
		return authentication != null && authentication.getPrincipal() instanceof Player player ? Optional.of(player) : Optional.empty();
	}

	/** For what guests may not use. The browser hides it too, but this is what stops them. */
	static void mustBeSignedIn() {
		if (signedIn().isEmpty()) {
			throw new SignInNeeded();
		}
	}

	/** A cookie counts only if we issued it and no account owns that guest, so an old one never opens an account. */
	Optional<UUID> find(HttpServletRequest request) {
		Optional<Player> player = signedIn();
		if (player.isPresent()) {
			return player.map(Player::guestId);
		}
		Cookie cookie = WebUtils.getCookie(request, COOKIE);
		if (cookie == null) {
			return Optional.empty();
		}
		try {
			return Optional.of(UUID.fromString(cookie.getValue())).filter(attempts::guestIsFree);
		}
		catch (IllegalArgumentException notAnId) {
			return Optional.empty();
		}
	}

	/** Creates a guest the first time someone plays, so opening the page alone leaves no row behind. */
	UUID findOrCreate(HttpServletRequest request, HttpServletResponse response) {
		return find(request).orElseGet(() -> {
			UUID guest = attempts.newGuest();
			setCookie(guest.toString(), Duration.ofDays(365), request, response);
			return guest;
		});
	}

	void forget(HttpServletRequest request, HttpServletResponse response) {
		setCookie("", Duration.ZERO, request, response);
	}

	private static void setCookie(String value, Duration age, HttpServletRequest request, HttpServletResponse response) {
		ResponseCookie cookie = ResponseCookie.from(COOKIE, value)
			.httpOnly(true)
			.secure(request.isSecure())
			.sameSite("Lax")
			.path("/")
			.maxAge(age)
			.build();
		response.addHeader(HttpHeaders.SET_COOKIE, cookie.toString());
	}
}
