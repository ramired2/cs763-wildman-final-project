package edu.bu.met.wildmancs763.discussions.security;

import org.owasp.html.HtmlPolicyBuilder;
import org.owasp.html.PolicyFactory;
import org.owasp.html.Sanitizers;
import org.springframework.stereotype.Component;

@Component
public class InputSanitizer {

    private final PolicyFactory richTextPolicy =
            Sanitizers.BLOCKS.and(Sanitizers.FORMATTING).and(Sanitizers.LINKS);
    private final PolicyFactory plainTextPolicy = new HtmlPolicyBuilder().toFactory();

    public String sanitizeRichText(String value) {
        return richTextPolicy.sanitize(value);
    }

    public String sanitizePlainText(String value) {
        return plainTextPolicy.sanitize(value);
    }
}
