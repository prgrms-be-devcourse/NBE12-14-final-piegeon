package world.chakchak.domain.user.dto;

import world.chakchak.domain.user.entity.AuthProvider;

public record MaskedAccountResponse(String maskedEmail, AuthProvider authProvider) {}
