package io.osvaldas.api.util;

public final class ExceptionMessages {

    public static final String CLIENT_NOT_FOUND = "Client with id %s does not exist.";

    public static final String LOAN_NOT_FOUND = "Loan with id %s does not exist.";

    public static final String LOAN_NOT_OPEN = "Loan with id %s is not open.";

    public static final String CLIENT_NOT_ACTIVE = "Client is not active.";

    public static final String ACTIVATION_LINK_INVALID = "Activation link is invalid or has expired.";

    public static final String CLIENT_ALREADY_EXIST = "Client with personal code already exists.";

    public static final String RISK_TOO_HIGH = "Risk is too high, because you are trying to get loan between %s and %s and you want to borrow the max amount!";

    public static final String AMOUNT_EXCEEDS = "The amount you are trying to borrow exceeds the max amount!";

    public static final String LOAN_LIMIT_EXCEEDS = "Too many loans taken in a single day.";

    public static final String REQUEST_CHANGED = "You already sent this request with another amount or term. Check your loans first.";

    public static final String IDEMPOTENCY_KEY_INVALID = "The Idempotency-Key header must have 1 to 64 characters and not be blank.";

    public static final String EMAIL_IN_USE = "Another login already uses this email.";

    public static final String LOGIN_DETAILS_REFUSED = "The login service doesn't accept this client's name or email.";

    public static final String LOGIN_SERVICE_UNAVAILABLE = "The login service is unavailable. Try again later.";

    private ExceptionMessages() {
    }

}
