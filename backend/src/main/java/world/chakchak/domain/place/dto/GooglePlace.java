package world.chakchak.domain.place.dto;

public record GooglePlace(
        String googlePlaceId,
        String name,
        String address,
        String placeType,
        String placeTypeLabel,
        String googleMapsUrl) {}
