package edu.uclm.esi.tysweb.beusu.dto;

import edu.uclm.esi.tysweb.beusu.model.AccountRole;

public record SessionResponse(String nombre, String email, String municipio, AccountRole role, boolean rentalAccessPaid) {
}
