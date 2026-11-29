package com.example.crud;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.web.servlet.support.SpringBootServletInitializer;

@SpringBootApplication
public class CrudApplication extends SpringBootServletInitializer {   // extends => deployable on ANY web container (WAR)

    @Override
    protected SpringApplicationBuilder configure(SpringApplicationBuilder builder) {
        return builder.sources(CrudApplication.class);
    }

    public static void main(String[] args) {
        SpringApplication.run(CrudApplication.class, args);
    }
}

src/main/java/com/example/crud/CrudApplication.java
