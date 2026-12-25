package com.hmdp.annotation;

import java.lang.annotation.*;


@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
@Documented
public @interface RateLimiter {

    
    String key() default "rate:limit";

    
    long windowSeconds() default 60;

    
    int count() default 10;

    
    String dimension() default "global";
}
