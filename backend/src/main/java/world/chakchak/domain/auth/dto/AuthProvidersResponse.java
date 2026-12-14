package world.chakchak.domain.auth.dto;

public record AuthProvidersResponse(boolean googleEnabled, boolean emailVerificationRequired) {}
