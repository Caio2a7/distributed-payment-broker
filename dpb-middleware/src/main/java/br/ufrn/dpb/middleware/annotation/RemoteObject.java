package br.ufrn.dpb.middleware.annotation;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.TYPE)
public @interface RemoteObject {
    String id();

    Lifecycle lifecycle() default Lifecycle.STATIC;

    int poolSize() default 8;

    long leaseMillis() default 30_000;

    enum Lifecycle { STATIC, PER_REQUEST, POOLED, CLIENT_DEPENDENT }
}
