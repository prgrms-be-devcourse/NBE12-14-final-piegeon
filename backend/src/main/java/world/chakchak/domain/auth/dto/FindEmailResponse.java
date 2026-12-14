package world.chakchak.domain.auth.dto;

import java.util.List;
import world.chakchak.domain.user.dto.MaskedAccountResponse;

public record FindEmailResponse(List<MaskedAccountResponse> accounts) {}
