package org.sample;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import org.springframework.aop.support.AopUtils;
import org.springframework.beans.factory.BeanCreationException;
import org.springframework.boot.test.context.TestComponent;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.dao.annotation.PersistenceExceptionTranslationPostProcessor;
import org.springframework.stereotype.Repository;

class RepositoryRuntimeTest {

    @Test
    void startsAnOpenRepositoryWithAClassProxy() {
        try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext()) {
            context.registerBean(PersistenceExceptionTranslationPostProcessor.class);
            context.registerBean(Catalogue.class);
            context.refresh();
            Catalogue catalogue = context.getBean(Catalogue.class);
            assertTrue(AopUtils.isCglibProxy(catalogue));
            assertEquals("catalogue", catalogue.lookup(" catalogue "));
        }
    }

    @Test
    void refusesFinalWhenAClassProxyIsRequired() {
        try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext()) {
            context.registerBean(PersistenceExceptionTranslationPostProcessor.class);
            context.registerBean(ClosedCatalogue.class);
            BeanCreationException failure = assertThrows(BeanCreationException.class, context::refresh);
            assertTrue(failure.getMostSpecificCause().toString().contains("Cannot subclass final class"));
        }
    }

    @Test
    void allowsFinalWithoutExceptionTranslation() {
        try (
            AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext(ClosedCatalogue.class)
        ) {
            ClosedCatalogue catalogue = context.getBean(ClosedCatalogue.class);
            assertFalse(AopUtils.isAopProxy(catalogue));
            assertEquals("unproxied", catalogue.lookup(" unproxied "));
            assertEquals("plain", catalogue.lookup("plain"));
        }
    }

    @Test
    void allowsFinalWithAnInterfaceProxy() {
        try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext()) {
            context.registerBean(PersistenceExceptionTranslationPostProcessor.class);
            context.registerBean(InterfaceCatalogue.class);
            context.refresh();
            Lookup catalogue = context.getBean(Lookup.class);
            assertTrue(AopUtils.isJdkDynamicProxy(catalogue));
            assertEquals("interface", catalogue.lookup(" interface "));
        }
    }

    @Repository
    @TestComponent
    static final class ClosedCatalogue {

        String lookup(String key) {
            return key.strip();
        }
    }

    @FunctionalInterface
    interface Lookup {

        String lookup(String key);
    }

    @Repository
    @TestComponent
    static final class InterfaceCatalogue implements Lookup {

        @Override
        public String lookup(String key) {
            return key.strip();
        }
    }
}
