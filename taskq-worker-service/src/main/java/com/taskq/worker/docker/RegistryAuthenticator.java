package com.taskq.worker.docker;

import com.github.dockerjava.api.model.AuthConfig;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import software.amazon.awssdk.services.ecr.EcrClient;
import software.amazon.awssdk.services.ecr.model.AuthorizationData;
import software.amazon.awssdk.services.ecr.model.GetAuthorizationTokenResponse;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * Supplies registry credentials for image pulls.
 *
 * <p>Why this exists: {@code amazon-ecr-credential-helper} authenticates the {@code docker}
 * CLI, but the worker pulls through docker-java, which drives the daemon's HTTP API. On that
 * path the daemon does not read {@code ~/.docker/config.json} — the client must send
 * credentials in the {@code X-Registry-Auth} header. Without this class every ECR pull fails
 * with {@code no basic auth credentials}, which is exactly what happened on the first real
 * deployment.
 *
 * <p>Tokens last 12 hours; they are cached and refreshed a few minutes early so a
 * long-running worker never pulls with an expired one. Credentials come from the EC2 instance
 * role via the default provider chain, so no secret is configured anywhere.
 *
 * <p>Non-ECR images (Docker Hub, local builds) return empty and pull anonymously as before —
 * so local development is unaffected and no AWS call is ever made there.
 */
@Component
public class RegistryAuthenticator {

    private static final Logger log = LoggerFactory.getLogger(RegistryAuthenticator.class);

    private static final Pattern ECR_HOST =
            Pattern.compile("^(\\d+)\\.dkr\\.ecr\\.([a-z0-9-]+)\\.amazonaws\\.com$");

    /** Refresh this far ahead of expiry so an in-flight pull cannot straddle the boundary. */
    private static final Duration REFRESH_MARGIN = Duration.ofMinutes(10);

    private volatile AuthConfig cachedAuth;
    private volatile Instant cachedAuthExpiry = Instant.EPOCH;
    private volatile String cachedRegistry;

    public Optional<AuthConfig> authFor(String image) {
        String registry = registryHostOf(image);
        if (registry == null || !ECR_HOST.matcher(registry).matches()) {
            return Optional.empty();
        }
        try {
            return Optional.of(ecrAuth(registry));
        } catch (RuntimeException e) {
            // Surface as a pull failure rather than a silent anonymous attempt, which would
            // fail later with a far less obvious message.
            throw new IllegalStateException(
                    "Could not obtain an ECR authorization token for " + registry
                            + " (is the instance role allowed ecr:GetAuthorizationToken?): " + e.getMessage(), e);
        }
    }

    private synchronized AuthConfig ecrAuth(String registry) {
        boolean stillValid = cachedAuth != null
                && registry.equals(cachedRegistry)
                && Instant.now().isBefore(cachedAuthExpiry.minus(REFRESH_MARGIN));
        if (stillValid) {
            return cachedAuth;
        }

        try (EcrClient ecr = EcrClient.create()) {
            GetAuthorizationTokenResponse response = ecr.getAuthorizationToken();
            AuthorizationData data = response.authorizationData().stream()
                    .findFirst()
                    .orElseThrow(() -> new IllegalStateException("ECR returned no authorization data"));

            // The token is base64 "AWS:<password>".
            String decoded = new String(Base64.getDecoder().decode(data.authorizationToken()), StandardCharsets.UTF_8);
            int separator = decoded.indexOf(':');
            if (separator < 0) {
                throw new IllegalStateException("Malformed ECR authorization token");
            }

            cachedAuth = new AuthConfig()
                    .withRegistryAddress(registry)
                    .withUsername(decoded.substring(0, separator))
                    .withPassword(decoded.substring(separator + 1));
            cachedAuthExpiry = data.expiresAt();
            cachedRegistry = registry;

            log.info("Obtained ECR authorization token for {} (expires {})", registry, cachedAuthExpiry);
            return cachedAuth;
        }
    }

    /** Returns the registry host of an image reference, or null when it names no registry. */
    static String registryHostOf(String image) {
        int firstSlash = image.indexOf('/');
        if (firstSlash < 0) {
            return null;
        }
        String candidate = image.substring(0, firstSlash);
        return (candidate.contains(".") || candidate.contains(":")) ? candidate : null;
    }
}
