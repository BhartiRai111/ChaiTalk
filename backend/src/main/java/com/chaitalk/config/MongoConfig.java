package com.chaitalk.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.data.mongodb.repository.config.EnableMongoRepositories;

/** Kept out of the application class so @WebMvcTest slices do not try to build Mongo repositories. */
@Configuration
@EnableMongoRepositories(basePackages = "com.chaitalk", considerNestedRepositories = true)
public class MongoConfig {
}
