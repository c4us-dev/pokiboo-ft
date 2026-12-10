package io.c4us.masterbackend.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
public class WebConfig implements WebMvcConfigurer {

    /**
     * Sert les fichiers uploadés depuis le dossier des photos (voir Constant.PHOTO_DIRECTORY)
     */
    @Override
    public void addResourceHandlers(ResourceHandlerRegistry registry) {
        // Chemin vers le dossier Uploads
        String path = "file:" + io.c4us.masterbackend.constant.Constant.PHOTO_DIRECTORY;
        
        registry.addResourceHandler("/uploads/**")
                .addResourceLocations(path);
    }
}