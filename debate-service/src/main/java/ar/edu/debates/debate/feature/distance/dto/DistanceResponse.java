package ar.edu.debates.debate.feature.distance.dto;

import java.math.BigDecimal;

public record DistanceResponse(String origen, String destino, BigDecimal kilometros, String duracionTexto) { }
