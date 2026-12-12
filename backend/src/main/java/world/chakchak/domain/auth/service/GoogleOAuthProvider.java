package world.chakchak.domain.auth.service;

public interface GoogleOAuthProvider {

    boolean isEnabled();

    String buildAuthorizeUrl(String state);

    GoogleUserProfile fetchUserProfile(String authorizationCode);

    record GoogleUserProfile(String sub, String email, boolean emailVerified, String name) {}
}
