package world.chakchak.domain.schedule.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalTime;

public record UpdateItemRequest(
        @JsonFormat(pattern = "HH:mm") LocalTime startTime,
        @Size(max = 200) String memo,
        @NotNull Long dayVersion) {}
