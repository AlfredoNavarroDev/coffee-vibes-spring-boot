package com.alfredontdev.coffeevibes.payments.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

/** "status" is a payment status, or the order status when nothing was asked to the provider. */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record VerifyResponse(String status, String orderStatus, Boolean alreadyProcessed, String message) {}
