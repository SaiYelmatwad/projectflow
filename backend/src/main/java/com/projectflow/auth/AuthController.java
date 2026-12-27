package com.projectflow.auth;

import com.projectflow.common.ApiException;
import com.projectflow.config.AppProperties;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.time.Duration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/auth")
public class AuthController {
    private static final String COOKIE = "pf_refresh";

    record Register(@NotBlank @Email String email, @NotBlank @Size(min = 12, max = 72) String password,
                    @NotBlank @Size(max = 100) String displayName) {}
    record Login(@NotBlank String email, @NotBlank String password) {}
    record AccessToken(String accessToken) {}

    private final AuthService auth;
    private final AppProperties props;

    public AuthController(AuthService auth, AppProperties props) {
        this.auth = auth;
        this.props = props;
    }

    @PostMapping("/register")
    ResponseEntity<AccessToken> register(@Valid @RequestBody Register r) {
        return respond(auth.register(r.email(), r.password(), r.displayName()));
    }

    @PostMapping("/login")
    ResponseEntity<AccessToken> login(@Valid @RequestBody Login r) {
        return respond(auth.login(r.email(), r.password()));
    }

    @PostMapping("/refresh")
    ResponseEntity<AccessToken> refresh(@CookieValue(name = COOKIE, required = false) String token) {
        if (token == null) throw ApiException.unauthorized("Missing refresh token");
        return respond(auth.refresh(token));
    }

    @PostMapping("/logout")
    ResponseEntity<Void> logout(@CookieValue(name = COOKIE, required = false) String token) {
        if (token != null) auth.logout(token);
        return ResponseEntity.noContent().header(HttpHeaders.SET_COOKIE, cookie("", Duration.ZERO)).build();
    }

    private ResponseEntity<AccessToken> respond(AuthService.Tokens t) {
        return ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE, cookie(t.refreshToken(), props.jwt().refreshTtl()))
                .body(new AccessToken(t.accessToken()));
    }

    private String cookie(String value, Duration maxAge) {
        return ResponseCookie.from(COOKIE, value).httpOnly(true).secure(props.cookieSecure())
                .sameSite("Strict").path("/api/auth").maxAge(maxAge).build().toString();
    }
}
