/**
 * Inbound live surveillance feed adapter for the OpenSky Network REST API (Feature 1.3).
 *
 * <p>Handles OAuth2 client-credentials token lifecycle, state-vector polling, credit budgeting,
 * rotorcraft classification, and feed health monitoring while keeping all HTTP and OpenSky-specific
 * concerns outside {@code dk.helitrack.domain}.
 */
package dk.helitrack.adapter.in.opensky;
