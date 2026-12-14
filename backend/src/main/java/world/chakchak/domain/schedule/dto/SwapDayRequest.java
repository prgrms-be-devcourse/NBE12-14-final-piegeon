package world.chakchak.domain.schedule.dto;

import jakarta.validation.constraints.NotNull;

public record SwapDayRequest(
        @NotNull Long dayVersion, @NotNull Long otherDayId, @NotNull Long otherDayVersion) {}
