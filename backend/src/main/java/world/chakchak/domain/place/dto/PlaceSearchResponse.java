package world.chakchak.domain.place.dto;

import java.util.List;

public record PlaceSearchResponse(List<PlaceSearchItem> places, String nextPageToken) {

    public record PlaceSearchItem(
            String googlePlaceId,
            String name,
            String address,
            String placeType,
            String placeTypeLabel,
            String googleMapsUrl,
            boolean alreadyRegistered) {}
}
