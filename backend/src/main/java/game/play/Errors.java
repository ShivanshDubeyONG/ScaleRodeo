package game.play;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import game.engine.InvalidDesignException;
import game.engine.InvalidDesignException.Issue;
import game.play.Guests.SignInNeeded;

/** Every rejected request comes back in one shape: a list of issues the browser can show. */
@RestControllerAdvice
class Errors {

	record Rejection(List<Issue> issues) {
	}

	/** The rules do not allow this now, or there is no such thing. */
	static class Refused extends RuntimeException {

		private final HttpStatus status;

		private final String code;

		Refused(HttpStatus status, String code, String message) {
			super(message);
			this.status = status;
			this.code = code;
		}

		Refused(String code, String message) {
			this(HttpStatus.CONFLICT, code, message);
		}
	}

	@ExceptionHandler
	ResponseEntity<Rejection> refused(Refused refused) {
		return ResponseEntity.status(refused.status).body(new Rejection(List.of(new Issue(refused.code, refused.getMessage()))));
	}

	@ExceptionHandler
	@ResponseStatus(HttpStatus.UNPROCESSABLE_CONTENT)
	Rejection invalid(InvalidDesignException invalid) {
		return new Rejection(invalid.issues());
	}

	@ExceptionHandler
	@ResponseStatus(HttpStatus.UNAUTHORIZED)
	Rejection signInNeeded(SignInNeeded needed) {
		return new Rejection(List.of(new Issue("sign_in", "You need an account for this. Sign up or sign in first.")));
	}

	@ExceptionHandler
	@ResponseStatus(HttpStatus.BAD_REQUEST)
	Rejection unreadable(HttpMessageNotReadableException unreadable) {
		return new Rejection(List.of(new Issue("malformed", "That request could not be read. Reload the page and try again.")));
	}
}
