package com.chatme.registration.client.hlr;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

public record HlrResponse(
        String error,

        @JsonProperty("telephone_number_type") String lineType,

        @JsonProperty("live_status") String liveStatus,

        @JsonProperty("is_ported") String ported,

        @JsonProperty("current_network_details") NetworkDetails networkDetails) {

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record NetworkDetails(
            String name,

            String mccmnc,

            @JsonProperty("country_iso3") String countryIso3) {}
}
