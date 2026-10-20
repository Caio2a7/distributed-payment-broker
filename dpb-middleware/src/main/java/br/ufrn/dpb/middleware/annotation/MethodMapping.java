package br.ufrn.dpb.middleware.annotation;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.METHOD)
public @interface MethodMapping {
    HttpMethod method() default HttpMethod.POST;

    String path();

    enum HttpMethod { GET, POST, PUT, DELETE }
}
