package edu.uclm.esi.tysweb.bealquileres.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

@JsonIgnoreProperties(ignoreUnknown = true)
public record PropertiesDto(
        @JsonProperty("component_ThoroughfareName") String componentThoroughfareName,
        @JsonProperty("locator_designator_addressNumber") String locatorDesignatorAddressNumber,
        @JsonProperty("locator_designator_addressNumberExtension") String numberExtension,
        @JsonProperty("component_PostalDescriptor") String postalCode,
        @JsonProperty("component_AdminUnitName_4") String municipality,
        @JsonProperty("component_AdminUnitName_3") String province) {
}
