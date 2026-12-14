package world.chakchak.infra.oauth;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.util.UriComponentsBuilder;
import world.chakchak.domain.auth.errorcode.AuthErrorCode;
import world.chakchak.domain.auth.service.GoogleOAuthProvider;
import world.chakchak.global.error.BusinessException;

@Slf4j
@Component
@RequiredArgsConstructor
public class GoogleOAuthClient implements GoogleOAuthProvider {

    private final RestClient googleOAuthRestClient;
    private final GoogleOAuthProperties properties;

    @Override
    public boolean isEnabled() {
        return properties.isConfigured();
    }

    @Override
    public String buildAuthorizeUrl(String state) {
        if (!isEnabled()) {
            throw new BusinessException(AuthErrorCode.OAUTH_NOT_CONFIGURED);
        }
        return UriComponentsBuilder.fromUriString(properties.authorizeUri())
                .queryParam("client_id", properties.clientId())
                .queryParam("redirect_uri", properties.redirectUri())
                .queryParam("response_type", "code")
                .queryParam("scope", "openid email profile")
                .queryParam("state", state)
                .queryParam("prompt", "select_account")
                .build()
                .encode()
                .toUriString();
    }

    @Override
    public GoogleUserProfile fetchUserProfile(String authorizationCode) {
        if (!isEnabled()) {
            throw new BusinessException(AuthErrorCode.OAUTH_NOT_CONFIGURED);
        }
        String accessToken = exchangeToken(authorizationCode);
        return fetchUserInfo(accessToken);
    }

    private String exchangeToken(String authorizationCode) {
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("code", authorizationCode);
        form.add("client_id", properties.clientId());
        form.add("client_secret", properties.clientSecret());
        form.add("redirect_uri", properties.redirectUri());
        form.add("grant_type", "authorization_code");

        try {
            TokenResponse token =
                    googleOAuthRestClient
                            .post()
                            .uri(properties.tokenUri())
                            .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                            .body(form)
                            .retrieve()
                            .body(TokenResponse.class);
            if (token == null || token.accessToken() == null || token.accessToken().isBlank()) {
                throw new BusinessException(AuthErrorCode.OAUTH_PROVIDER_ERROR);
            }
            return token.accessToken();
        } catch (RestClientException e) {
            log.warn("Google OAuth 토큰 교환 실패: {}", e.getMessage());
            throw new BusinessException(AuthErrorCode.OAUTH_PROVIDER_ERROR);
        }
    }

    private GoogleUserProfile fetchUserInfo(String accessToken) {
        try {
            UserInfoResponse info =
                    googleOAuthRestClient
                            .get()
                            .uri(properties.userinfoUri())
                            .headers(headers -> headers.setBearerAuth(accessToken))
                            .retrieve()
                            .body(UserInfoResponse.class);
            if (info == null
                    || info.sub() == null
                    || info.sub().isBlank()
                    || info.email() == null
                    || info.email().isBlank()) {
                throw new BusinessException(AuthErrorCode.OAUTH_PROVIDER_ERROR);
            }
            return new GoogleUserProfile(
                    info.sub(),
                    info.email(),
                    Boolean.TRUE.equals(info.emailVerified()),
                    info.name());
        } catch (RestClientException e) {
            log.warn("Google OAuth 사용자 정보 조회 실패: {}", e.getMessage());
            throw new BusinessException(AuthErrorCode.OAUTH_PROVIDER_ERROR);
        }
    }

    private record TokenResponse(@JsonProperty("access_token") String accessToken) {}

    private record UserInfoResponse(
            String sub,
            String email,
            @JsonProperty("email_verified") Boolean emailVerified,
            String name) {}
}
