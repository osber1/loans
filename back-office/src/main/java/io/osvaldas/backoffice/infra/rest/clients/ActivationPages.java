package io.osvaldas.backoffice.infra.rest.clients;

final class ActivationPages {

    static final String CONFIRMATION_PAGE = page("Activate your account", """
        <p>Select the button below to finish setting up your account.</p>
        <form method="post" onsubmit="this.querySelector('button').disabled = true"><button type="submit">Activate account</button></form>
        """);

    static final String ACTIVATED_PAGE = page("Your account is activated", """
        <p>Check your email to choose a password. The link in it works for 24 hours.</p>
        """);

    static final String INVALID_LINK_PAGE = page("This link doesn't work", """
        <p>It may have expired or already been used, or part of the address may be missing.</p>
        <p>If you've already activated your account, there's nothing more to do. Otherwise, try opening the link
        from your activation email again.</p>
        """);

    static final String EXPIRED_LINK_PAGE = page("This link has expired", """
        <p>Your account hasn't been activated, and this link can no longer be used.</p>
        <p>Please contact us for help.</p>
        """);

    static final String EMAIL_IN_USE_PAGE = page("This email is already used", """
        <p>Your account hasn't been activated, because another account uses the same email address.</p>
        <p>Please contact us for help.</p>
        """);

    static final String DETAILS_REFUSED_PAGE = page("We couldn't activate your account", """
        <p>Your account hasn't been activated, because our login service doesn't accept your name or email address.
        Trying again won't help.</p>
        <p>Please contact us for help.</p>
        """);

    static final String UNAVAILABLE_PAGE = page("Please try again later", """
        <p>We have a temporary problem on our side. Open the link from your activation email again in a few minutes.</p>
        """);

    private static final String LAYOUT = """
        <!doctype html>
        <html lang="en">
        <head>
        <meta charset="utf-8">
        <meta name="viewport" content="width=device-width, initial-scale=1">
        <title>{{title}}</title>
        <style>
        body { margin: 0; padding: 40px 16px; background: #f1f4f9; color: #3d4a60;
          font: 16px/26px -apple-system, "Segoe UI", Roboto, Helvetica, Arial, sans-serif; }
        main { max-width: 520px; margin: 0 auto; }
        .brand { margin: 0 4px 20px; font-size: 20px; line-height: 28px; font-weight: 700; color: #14213d; }
        .card { padding: 40px 32px; background: #fff; border: 1px solid #dfe5ee; border-radius: 12px; }
        h1 { margin: 0 0 24px; font-size: 26px; line-height: 34px; color: #14213d; }
        p { margin: 0; }
        p + p { margin-top: 16px; }
        form { margin: 28px 0 0; }
        button { padding: 14px 28px; border: 1px solid #1f5eff; border-radius: 8px; background: #1f5eff;
          color: #fff; font: inherit; font-weight: 600; line-height: 20px; cursor: pointer; }
        button:hover { background: #174bd1; border-color: #174bd1; }
        button:focus-visible { outline: 3px solid #14213d; outline-offset: 2px; }
        </style>
        </head>
        <body>
        <main>
        <p class="brand">Loans</p>
        <div class="card">
        <h1>{{title}}</h1>
        {{content}}</div>
        </main>
        </body>
        </html>
        """;

    private ActivationPages() {
    }

    private static String page(String title, String content) {
        return LAYOUT.replace("{{title}}", title).replace("{{content}}", content);
    }

}
