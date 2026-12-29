package com.yxw1268.fyp.service.plan;

/**
 * What a user's weigh-ins said about the calories they really burn, on the day a plan was made. Each
 * plan carries it, so what was learned is still known after the weigh-ins it came from are out of
 * the energy model's window, or after weeks without any.
 *
 * @param maintenanceKcal the maintenance estimate, read against the plan's targets
 * @param sdKcal how uncertain it is, one SD
 * @param weightKg the body weight it is for
 */
public record Learned(int maintenanceKcal, int sdKcal, double weightKg) {}
