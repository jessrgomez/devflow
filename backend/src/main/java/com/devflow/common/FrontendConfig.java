package com.devflow.common;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.ViewControllerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import org.springframework.web.servlet.resource.PathResourceResolver;

/**
 * One-server deployment: with DEVFLOW_STATIC_DIR pointing at the built frontend
 * (dist/), the API serves the app on the same origin, so sessions, CSRF and the
 * live WebSocket need no proxy or CORS.
 *
 * - Files that exist are served. Vite's hashed /assets/* never change, so
 *   browsers keep them for a year; everything else (index.html) is revalidated.
 * - Any other path that isn't under /api and doesn't look like a file
 *   (/projects/WEB, /qa/WEB...) is a page of the app: index.html, and the
 *   router shows it. Unknown /api paths and missing files stay 404.
 */
@Configuration
public class FrontendConfig implements WebMvcConfigurer {

    private final String location;

    public FrontendConfig(DevflowProperties properties) {
        this.location = properties.staticDir() == null ? null : locationOf(properties.staticDir());
    }

    @Override
    public void addResourceHandlers(ResourceHandlerRegistry registry) {
        if (location == null) {
            return;
        }
        registry.addResourceHandler("/assets/**")
                .addResourceLocations(location + "assets/")
                .setCacheControl(CacheControl.maxAge(Duration.ofDays(365)).cachePublic().immutable());
        registry.addResourceHandler("/**")
                .addResourceLocations(location)
                .setCacheControl(CacheControl.noCache())
                .resourceChain(false)
                .addResolver(new AppPageResolver());
    }

    /** The resource handler skips the empty path, so "/" is forwarded to the app explicitly. */
    @Override
    public void addViewControllers(ViewControllerRegistry registry) {
        if (location != null) {
            registry.addViewController("/").setViewName("forward:/index.html");
        }
    }

    /** "file:/.../dist/". Fails at startup if the folder has no index.html (a wrong path or a missing build). */
    private static String locationOf(String staticDir) {
        Path dir = Path.of(staticDir).toAbsolutePath().normalize();
        if (!Files.isRegularFile(dir.resolve("index.html"))) {
            throw new IllegalStateException("DEVFLOW_STATIC_DIR (" + dir + ") has no index.html. "
                    + "Run \"npm run build\" and point it at the dist folder.");
        }
        String uri = dir.toUri().toString();
        return uri.endsWith("/") ? uri : uri + "/";
    }

    static final class AppPageResolver extends PathResourceResolver {

        @Override
        protected Resource getResource(String path, Resource location) throws IOException {
            Resource file = super.getResource(path, location);
            if (file != null) {
                return file;
            }
            return isAppPage(path) ? super.getResource("index.html", location) : null;
        }

        static boolean isAppPage(String path) {
            String lastSegment = path.substring(path.lastIndexOf('/') + 1);
            return !path.equals("api") && !path.startsWith("api/") && !lastSegment.contains(".");
        }
    }
}
