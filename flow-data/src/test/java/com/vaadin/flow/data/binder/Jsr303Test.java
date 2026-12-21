/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.data.binder;

import jakarta.validation.Validation;

import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.InvocationTargetException;
import java.net.URL;
import java.net.URLClassLoader;

import org.apache.commons.io.IOUtils;
import org.junit.jupiter.api.Test;

import com.vaadin.flow.data.binder.testcomponents.TestTextField;
import com.vaadin.flow.internal.BeanUtil;
import com.vaadin.flow.server.VaadinServlet;
import com.vaadin.flow.tests.data.bean.BeanToValidate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * @author Vaadin Ltd
 * @since 1.0
 *
 */
class Jsr303Test {

    private static class TestClassLoader extends URLClassLoader {

        public TestClassLoader() {
            super(new URL[0], Thread.currentThread().getContextClassLoader());
        }

        @Override
        public Class<?> loadClass(String name) throws ClassNotFoundException {
            String vaadinPackagePrefix = VaadinServlet.class.getPackage()
                    .getName();
            vaadinPackagePrefix = vaadinPackagePrefix.substring(0,
                    vaadinPackagePrefix.lastIndexOf('.'));
            if (name.equals(UnitTest.class.getName())) {
                super.loadClass(name);
            } else if (name
                    .startsWith(Validation.class.getPackage().getName())) {
                throw new ClassNotFoundException();
            } else if (name.startsWith(vaadinPackagePrefix)) {
                String path = name.replace('.', '/').concat(".class");
                URL resource = Thread.currentThread().getContextClassLoader()
                        .getResource(path);
                InputStream stream;
                try {
                    stream = resource.openStream();
                    byte[] bytes = IOUtils.toByteArray(stream);
                    return defineClass(name, bytes, 0, bytes.length);
                } catch (IOException e) {
                    throw new RuntimeException(e);
                }
            }
            return super.loadClass(name);
        }
    }

    public interface UnitTest {
        void execute();
    }

    public static class Jsr303UnitTest implements UnitTest {

        private final TestTextField nameField = new TestTextField();

        @Override
        public void execute() {
            assertFalse(BeanUtil.checkBeanValidationAvailable());

            Binder<BeanToValidate> binder = new Binder<>(BeanToValidate.class);
            BeanToValidate item = new BeanToValidate();
            String name = "Johannes";
            item.setFirstname(name);
            item.setAge(32);

            binder.bind(nameField, "firstname");
            binder.setBean(item);

            assertEquals(name, nameField.getValue());

            // BeanToValidate : @Size(min = 3, max = 16) for the firstName
            nameField.setValue("a");
            assertEquals(nameField.getValue(), item.getFirstname());

            try {
                BeanValidationBinder<BeanToValidate> beanValidationBinder = new BeanValidationBinder<>(
                        BeanToValidate.class);
                fail();
            } catch (IllegalStateException ignore) {
                // an exception has to be thrown
            }
        }

    }

    @Test
    void beanBinderWithoutJsr303()
            throws ClassNotFoundException, NoSuchMethodException,
            SecurityException, InstantiationException, IllegalAccessException,
            IllegalArgumentException, InvocationTargetException, IOException {
        try (URLClassLoader loader = new TestClassLoader()) {
            Class<?> clazz = loader.loadClass(Jsr303UnitTest.class.getName());
            UnitTest test = (UnitTest) clazz.getDeclaredConstructor()
                    .newInstance();
            test.execute();
        }
    }

}
