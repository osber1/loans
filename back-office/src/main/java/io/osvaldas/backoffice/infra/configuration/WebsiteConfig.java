package io.osvaldas.backoffice.infra.configuration;

import java.time.Duration;

import org.springframework.context.annotation.Configuration;
import org.springframework.http.CacheControl;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.ViewControllerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
public class WebsiteConfig implements WebMvcConfigurer {

    private static final String WEBSITE = "/app/";

    @Override
    public void addViewControllers(ViewControllerRegistry registry) {
        registry.addRedirectViewController("/", WEBSITE);
        registry.addRedirectViewController("/app", WEBSITE);
        registry.addViewController(WEBSITE).setViewName("forward:/app/index.html");
    }

    // The names of these files change with their content. Spring Security forbids caching everything else
    @Override
    public void addResourceHandlers(ResourceHandlerRegistry registry) {
        registry.addResourceHandler("/app/assets/**")
            .addResourceLocations("classpath:/static/app/assets/")
            .setCacheControl(CacheControl.maxAge(Duration.ofDays(365)).cachePublic().immutable());
    }

}
