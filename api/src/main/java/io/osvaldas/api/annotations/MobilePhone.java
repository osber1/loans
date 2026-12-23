package io.osvaldas.api.annotations;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;

@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target({ElementType.FIELD, ElementType.PARAMETER, ElementType.RECORD_COMPONENT})
@Constraint(validatedBy = MobilePhoneValidator.class)
public @interface MobilePhone {

    Class<?>[] groups() default {};

    Class<? extends Payload>[] payload() default {};

    String message() default "Phone number must be 11 digits length and start with country code.";

}
