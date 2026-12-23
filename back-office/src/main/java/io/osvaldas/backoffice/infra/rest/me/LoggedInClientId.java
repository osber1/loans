package io.osvaldas.backoffice.infra.rest.me;

import static java.lang.annotation.ElementType.PARAMETER;
import static java.lang.annotation.RetentionPolicy.RUNTIME;

import java.lang.annotation.Retention;
import java.lang.annotation.Target;

import org.springframework.security.core.annotation.AuthenticationPrincipal;

import io.swagger.v3.oas.annotations.Parameter;

@Target(PARAMETER)
@Retention(RUNTIME)
@Parameter(hidden = true)
@AuthenticationPrincipal(expression = "getClaimAsString('preferred_username')")
@interface LoggedInClientId {

}
