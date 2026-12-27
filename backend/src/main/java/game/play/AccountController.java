package game.play;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.regex.Pattern;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.authentication.logout.SecurityContextLogoutHandler;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import game.engine.InvalidDesignException.Issue;
import game.play.Accounts.Account;
import game.play.Accounts.AlreadyClaimed;
import game.play.Accounts.NameTaken;
import game.play.Errors.Rejection;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/** Signing up, in and out. */
@RestController
@RequestMapping("/api/account")
class AccountController {

	private static final Pattern NAME = Pattern.compile("[A-Za-z0-9_]{3,20}");

	private static final int SHORTEST_PASSWORD = 8;

	/** BCrypt cannot use more. */
	private static final int LONGEST_PASSWORD_BYTES = 72;

	record Credentials(String name, String password) {
	}

	/** @param name missing for a guest */
	record AccountView(String name) {
	}

	private final Accounts accounts;

	private final Guests guests;

	private final PasswordEncoder passwords;

	private final AuthenticationManager authentication;

	private final SecurityContextRepository sessions;

	private final SecurityContextLogoutHandler signOut = new SecurityContextLogoutHandler();

	AccountController(Accounts accounts, Guests guests, PasswordEncoder passwords, AuthenticationManager authentication,
			SecurityContextRepository sessions) {
		this.accounts = accounts;
		this.guests = guests;
		this.passwords = passwords;
		this.authentication = authentication;
		this.sessions = sessions;
	}

	@GetMapping
	AccountView show() {
		return new AccountView(Guests.signedIn().map(Account::name).orElse(null));
	}

	@PostMapping(path = "/sign-up", consumes = MediaType.APPLICATION_JSON_VALUE)
	ResponseEntity<?> signUp(@RequestBody Credentials wanted, HttpServletRequest request, HttpServletResponse response) {
		if (Guests.signedIn().isPresent()) {
			return refuse(HttpStatus.CONFLICT, "signed_in", "You are already signed in. Go back to the levels to sign out first.");
		}
		if (wanted.name() == null || !NAME.matcher(wanted.name()).matches()) {
			return refuse(HttpStatus.UNPROCESSABLE_CONTENT, "bad_name", "Use 3 to 20 letters, numbers or _ for your name.");
		}
		if (wanted.password() == null || wanted.password().length() < SHORTEST_PASSWORD) {
			return refuse(HttpStatus.UNPROCESSABLE_CONTENT, "bad_password",
					"Use at least " + SHORTEST_PASSWORD + " characters for your password.");
		}
		if (wanted.password().getBytes(StandardCharsets.UTF_8).length > LONGEST_PASSWORD_BYTES) {
			return refuse(HttpStatus.UNPROCESSABLE_CONTENT, "bad_password", "That password is too long.");
		}
		Account account = accounts.create(wanted.name(), passwords.encode(wanted.password()), guests.find(request));
		guests.forget(request, response);
		return start(UsernamePasswordAuthenticationToken.authenticated(account, null, account.getAuthorities()), request, response);
	}

	/** Progress made as a guest stays with the guest, and is there again after signing out. */
	@PostMapping(path = "/sign-in", consumes = MediaType.APPLICATION_JSON_VALUE)
	ResponseEntity<?> signIn(@RequestBody Credentials given, HttpServletRequest request, HttpServletResponse response) {
		return start(authentication.authenticate(
				UsernamePasswordAuthenticationToken.unauthenticated(given.name(), given.password())), request, response);
	}

	@PostMapping(path = "/sign-out", consumes = MediaType.APPLICATION_JSON_VALUE)
	AccountView signOut(HttpServletRequest request, HttpServletResponse response) {
		signOut.logout(request, response, SecurityContextHolder.getContext().getAuthentication());
		return new AccountView(null);
	}

	/** Always a new session, so nothing is left of whoever was signed in before. */
	private ResponseEntity<?> start(Authentication player, HttpServletRequest request, HttpServletResponse response) {
		signOut.logout(request, response, null);
		SecurityContext context = SecurityContextHolder.createEmptyContext();
		context.setAuthentication(player);
		SecurityContextHolder.setContext(context);
		sessions.saveContext(context, request, response);
		return ResponseEntity.ok(new AccountView(player.getName()));
	}

	@ExceptionHandler
	ResponseEntity<?> nameTaken(NameTaken taken) {
		return refuse(HttpStatus.CONFLICT, "name_taken", "That name is taken. If it is yours, sign in instead.");
	}

	@ExceptionHandler
	ResponseEntity<?> alreadyClaimed(AlreadyClaimed claimed) {
		return refuse(HttpStatus.CONFLICT, "already_claimed", "This progress was just saved to an account. Sign in to see it.");
	}

	/** The same answer for a wrong name and a wrong password. */
	@ExceptionHandler
	ResponseEntity<?> wrong(AuthenticationException wrong) {
		return refuse(HttpStatus.UNAUTHORIZED, "wrong_password", "That name and password do not match.");
	}

	private static ResponseEntity<Rejection> refuse(HttpStatus status, String code, String message) {
		return ResponseEntity.status(status).body(new Rejection(List.of(new Issue(code, message))));
	}
}
