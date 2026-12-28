package ru.glashiii.verdensvogter.backup

import org.springframework.beans.factory.annotation.Value
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.security.config.Customizer
import org.springframework.security.config.annotation.web.builders.HttpSecurity
import org.springframework.security.config.http.SessionCreationPolicy
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator
import org.springframework.security.oauth2.core.OAuth2Error
import org.springframework.security.oauth2.core.OAuth2TokenValidator
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.security.oauth2.jwt.JwtDecoder
import org.springframework.security.oauth2.jwt.JwtValidators
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder
import org.springframework.security.web.SecurityFilterChain

@Configuration(proxyBeanMethods = false)
class SecurityConfiguration {
    @Bean
    fun security(http: HttpSecurity): SecurityFilterChain = http
        .csrf { it.disable() }
        .sessionManagement { it.sessionCreationPolicy(SessionCreationPolicy.STATELESS) }
        .authorizeHttpRequests { it.anyRequest().authenticated() }
        .oauth2ResourceServer { it.jwt(Customizer.withDefaults()) }
        .build()

    @Bean
    fun jwtDecoder(
        @Value("\${backup.auth.jwks-uri}") jwksUri: String,
        @Value("\${backup.auth.issuer}") issuer: String,
        @Value("\${backup.auth.audience:}") audience: String,
    ): JwtDecoder {
        val claims = OAuth2TokenValidator<Jwt> { token ->
            val hasAccount = token.subject?.toLongOrNull()?.let { it > 0 } == true
            val hasAudience = audience.isBlank() || token.audience?.contains(audience) == true
            if (hasAccount && hasAudience && token.expiresAt != null) {
                OAuth2TokenValidatorResult.success()
            } else {
                OAuth2TokenValidatorResult.failure(OAuth2Error("invalid_token", "Invalid backup claims", null))
            }
        }
        return NimbusJwtDecoder.withJwkSetUri(jwksUri).build().apply {
            setJwtValidator(DelegatingOAuth2TokenValidator(JwtValidators.createDefaultWithIssuer(issuer), claims))
        }
    }
}
