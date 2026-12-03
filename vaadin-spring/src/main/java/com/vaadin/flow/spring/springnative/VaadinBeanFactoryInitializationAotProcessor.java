/*
 * Copyright 2000-2026 Vaadin Ltd.
 *
 * Licensed under the Apache License, Version 2.0 (the "License"); you may not
 * use this file except in compliance with the License. You may obtain a copy of
 * the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS, WITHOUT
 * WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied. See the
 * License for the specific language governing permissions and limitations under
 * the License.
 */
package com.vaadin.flow.spring.springnative;

import java.lang.annotation.Annotation;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Function;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.aot.hint.BindingReflectionHintsRegistrar;
import org.springframework.aot.hint.MemberCategory;
import org.springframework.aot.hint.RuntimeHints;
import org.springframework.aot.hint.TypeReference;
import org.springframework.beans.factory.BeanFactory;
import org.springframework.beans.factory.annotation.AnnotatedBeanDefinition;
import org.springframework.beans.factory.aot.BeanFactoryInitializationAotContribution;
import org.springframework.beans.factory.aot.BeanFactoryInitializationAotProcessor;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.beans.factory.support.AbstractBeanDefinition;
import org.springframework.beans.factory.support.BeanDefinitionBuilder;
import org.springframework.beans.factory.support.BeanDefinitionRegistry;
import org.springframework.boot.autoconfigure.AutoConfigurationPackages;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.core.ResolvableType;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.io.DefaultResourceLoader;
import org.springframework.core.io.ResourceLoader;
import org.springframework.core.type.filter.AnnotationTypeFilter;
import org.springframework.core.type.filter.AssignableTypeFilter;

import com.vaadin.flow.component.Component;
import com.vaadin.flow.component.ComponentEvent;
import com.vaadin.flow.component.ComponentEventBusUtil;
import com.vaadin.flow.component.UI;
import com.vaadin.flow.component.WebComponentExporter;
import com.vaadin.flow.component.page.AppShellConfigurator;
import com.vaadin.flow.component.page.JavaScriptResult;
import com.vaadin.flow.dom.Element;
import com.vaadin.flow.i18n.I18NProvider;
import com.vaadin.flow.internal.ReflectTools;
import com.vaadin.flow.js.JsDefinition;
import com.vaadin.flow.js.internal.JsDefinitionProxy;
import com.vaadin.flow.router.HasErrorParameter;
import com.vaadin.flow.router.HasUrlParameter;
import com.vaadin.flow.router.Layout;
import com.vaadin.flow.router.Route;
import com.vaadin.flow.router.RouteAlias;
import com.vaadin.flow.router.RouterLayout;
import com.vaadin.flow.server.PWA;
import com.vaadin.flow.server.auth.MenuAccessControl;
import com.vaadin.flow.spring.VaadinConfigurationProperties;
import com.vaadin.flow.spring.VaadinServletContextInitializer;
import com.vaadin.flow.spring.io.FilterableResourceResolver;

/**
 * Bean factory initialization AOT processor for Vaadin applications.
 * <p>
 * This processor handles ahead-of-time compilation requirements for Vaadin Flow
 * applications, including registering route classes as beans and providing
 * runtime hints for reflection, resources, and JNI access required by Flow
 * components.
 * 
 * @since 24.0
 */
public class VaadinBeanFactoryInitializationAotProcessor
        implements BeanFactoryInitializationAotProcessor {

    private static final Logger logger = LoggerFactory
            .getLogger(VaadinBeanFactoryInitializationAotProcessor.class);

    /**
     * Creates the processor. Spring instantiates it.
     */
    public VaadinBeanFactoryInitializationAotProcessor() {
        // Default constructor
    }

    /**
     * Bean definition registered once the {@code @Route} classes have been
     * registered as beans, so that a later run over the same bean factory skips
     * that step.
     */
    public static class Marker {

        /**
         * Creates the marker.
         */
        public Marker() {
            // Default constructor
        }
    }

    @Override
    public BeanFactoryInitializationAotContribution processAheadOfTime(
            ConfigurableListableBeanFactory beanFactory) {
        // Find and register @Route classes so they can be created as beans at
        // runtime
        if (beanFactory instanceof BeanDefinitionRegistry) {
            findAndRegisterRoutes(
                    (BeanDefinitionRegistry & BeanFactory) beanFactory);
        } else {
            logger.error(
                    "Unable to register @Route classes as beans because the used bean factory is of type {} which does not implement {}",
                    beanFactory.getClass().getName(),
                    BeanDefinitionRegistry.class.getName());
        }

        return (generationContext, beanFactoryInitializationCode) -> {
            var hints = generationContext.getRuntimeHints();
            for (var pkg : AotScanPackages.getPackagesToScan(beanFactory)) {
                /*
                 * This aims to register most types in the project that are
                 * needed for Flow to function properly. Examples are @Route
                 * annotated classes, Component and event classes which are
                 * instantiated through reflection etc
                 */

                for (var c : getRouteTypesFor(pkg)) {
                    registerType(hints, c);
                    registerResources(hints, c);
                }
                boolean hasPWA = false;
                for (var c : getSubtypesOf(pkg, AppShellConfigurator.class)) {
                    registerType(hints, c);
                    registerResources(hints, c);
                    hasPWA = hasPWA || c.getAnnotation(PWA.class) != null;
                }
                if (hasPWA) {
                    hints.jni().registerType(
                            TypeReference.of("java.lang.System"),
                            MemberCategory.INVOKE_PUBLIC_METHODS);
                    for (String cls : getJNIClassesForPWA()) {
                        hints.jni().registerType(TypeReference.of(cls),
                                MemberCategory.values());
                    }
                }

                registerSubTypes(hints, pkg, Component.class);
                registerSubTypes(hints, pkg, RouterLayout.class);
                registerSubTypes(hints, pkg, HasErrorParameter.class,
                        VaadinBeanFactoryInitializationAotProcessor::getExceptionTypeFromHasErrorParameter);
                registerComponentEvents(hints, pkg);
                registerSubTypes(hints, pkg, HasUrlParameter.class);
                registerSubTypes(hints, pkg,
                        "com.vaadin.flow.data.converter.Converter");
                registerSubTypes(hints, pkg, WebComponentExporter.class);
                registerSubTypes(hints, pkg, I18NProvider.class);
                registerSubTypes(hints, pkg, MenuAccessControl.class);
            }
            registerJsDefinitions(hints, beanFactory);
        };
    }

    /**
     * Registers the JavaScript definitions that development mode finds, with
     * the same scan: the whole class path, without what it never scans and what
     * {@code vaadin.blocked-packages} blocks, or, when
     * {@code vaadin.allowed-packages} is set, only the allowed packages besides
     * the ones of Vaadin and of the application. So a definition of an add-on
     * outside the packages of the application is registered too. The packages
     * of Vaadin and of the application are always scanned without the
     * development mode filter, so a definition in a Vaadin package that
     * development mode never scans, such as the ones of Hilla and Copilot, is
     * registered as well. Each definition is implemented with a proxy, which
     * the native image has only when it is registered.
     */
    private void registerJsDefinitions(RuntimeHints hints,
            ConfigurableListableBeanFactory beanFactory) {
        ConfigurableEnvironment environment = beanFactory
                .getBean(ConfigurableEnvironment.class);
        Set<Class<?>> definitionTypes = new LinkedHashSet<>();
        if (VaadinConfigurationProperties.getAllowedPackages(environment)
                .isEmpty()) {
            // The empty package is the root of the class path
            definitionTypes.addAll(getJsDefinitionTypes("",
                    VaadinServletContextInitializer.createClassPathScanLoader(
                            new DefaultResourceLoader(), environment)));
        }
        ResourceLoader resourceLoader = new FilterableResourceResolver(
                new DefaultResourceLoader());
        for (String pkg : AotScanPackages.getPackagesToScan(beanFactory)) {
            definitionTypes.addAll(getJsDefinitionTypes(pkg, resourceLoader));
        }
        for (Class<?> definitionType : definitionTypes) {
            registerJsDefinition(hints, definitionType);
        }
    }

    private void registerSubTypes(RuntimeHints hints, String pkg,
            Class<?> cls) {
        registerSubTypes(hints, pkg, cls, null);
    }

    private void registerSubTypes(RuntimeHints hints, String pkg,
            String className) {
        try {
            Class<?> cls = Class.forName(className);
            for (var c : getSubtypesOf(pkg, cls)) {
                registerType(hints, c);
            }
        } catch (ClassNotFoundException | NoClassDefFoundError e) {
            // Ignore. this happens for e.g. Converter in a Hilla project where
            // you do not
            // have flow-data
        }
    }

    private void registerSubTypes(RuntimeHints hints, String pkg, Class<?> cls,
            Function<Class<?>, Set<Class<?>>> relatedTypesExtractor) {
        for (var c : getSubtypesOf(pkg, cls)) {
            registerType(hints, c);
            if (relatedTypesExtractor != null) {
                for (var related : relatedTypesExtractor.apply(c)) {
                    registerType(hints, related);
                }
            }
        }
    }

    /**
     * Registers the {@link ComponentEvent} subtypes in the given package along
     * with the types of their {@code @EventData} constructor parameters, so
     * that Jackson can decode the event data into them.
     */
    private void registerComponentEvents(RuntimeHints hints, String pkg) {
        Set<Class<?>> eventDataTypes = new HashSet<>();
        for (var c : getSubtypesOf(pkg, ComponentEvent.class)) {
            registerType(hints, c);
            eventDataTypes.addAll(getEventDataTypes(c));
        }
        if (!eventDataTypes.isEmpty()) {
            new BindingReflectionHintsRegistrar().registerReflectionHints(
                    hints.reflection(), eventDataTypes.toArray(new Class[0]));
        }
    }

    // Visible for testing
    static Set<Class<?>> getEventDataTypes(Class<?> eventType) {
        Set<Class<?>> types = new HashSet<>();
        for (Constructor<?> constructor : eventType.getConstructors()) {
            if (!ComponentEventBusUtil.isDomEventConstructor(constructor)) {
                continue;
            }
            Class<?>[] parameterTypes = constructor.getParameterTypes();
            // The first two parameters are the source and fromClient
            for (int i = 2; i < parameterTypes.length; i++) {
                Class<?> type = parameterTypes[i];
                while (type.isArray()) {
                    type = type.getComponentType();
                }
                if (isDecodedThroughReflection(type)) {
                    types.add(type);
                }
            }
        }
        return types;
    }

    /**
     * Checks whether Jackson decodes event data or a JavaScript result of the
     * given type through reflection. Components and elements are looked up from
     * the state tree instead, and JDK and Jackson types need no hints.
     */
    private static boolean isDecodedThroughReflection(Class<?> type) {
        if (type.isPrimitive() || Component.class.isAssignableFrom(type)
                || type == Element.class) {
            return false;
        }
        String packageName = type.getPackageName();
        return !packageName.startsWith("java.")
                && !packageName.startsWith("javax.")
                && !packageName.startsWith("jakarta.")
                && !packageName.startsWith("tools.jackson.");
    }

    // Visible for testing
    static Set<Class<?>> getExceptionTypeFromHasErrorParameter(Class<?> clazz) {
        Class<?> exceptionType = ReflectTools.getGenericInterfaceType(clazz,
                HasErrorParameter.class);
        if (exceptionType != null) {
            return Set.of(exceptionType);
        }
        return Set.of();
    }

    // Leaves out vaadin.allowed-packages on purpose: at runtime,
    // VaadinServletContextInitializer looks for routes only in its default
    // packages, not in the allowed packages, so a route that is only in an
    // allowed package is not registered and needs no bean.
    private static List<String> getPackagesWithRoutes(BeanFactory beanFactory) {
        List<String> packages = new ArrayList<String>();
        packages.add("com.vaadin");
        packages.addAll(AutoConfigurationPackages.get(beanFactory));
        return packages;
    }

    private <T extends BeanFactory & BeanDefinitionRegistry> void findAndRegisterRoutes(
            T beanFactory) {
        String markerBeanName = Marker.class.getName();
        logger.debug("Finding and registering routes");

        if (beanFactory.containsBeanDefinition(markerBeanName)) {
            logger.debug("Routes already registered");
            return;
        }

        Set<String> registeredClasses = new HashSet<>();
        for (String beanName : beanFactory.getBeanDefinitionNames()) {
            // Routes can be manually registered using @Component.
            // We should not register those again
            BeanDefinition def = beanFactory.getBeanDefinition(beanName);
            if (def.getBeanClassName() != null) {
                registeredClasses.add(def.getBeanClassName());
            }
        }

        for (String pkg : getPackagesWithRoutes(beanFactory)) {
            logger.debug("Scanning for @{} or @{} annotated beans in {}",
                    Route.class.getSimpleName(),
                    RouteAlias.class.getSimpleName(), pkg);
            for (var c : getRouteTypesFor(pkg)) {
                if (registeredClasses.contains(c.getName())) {
                    logger.debug(
                            "Skipping route class {} as it has already been registered as a bean",
                            c.getName());
                    continue;
                }
                registeredClasses.add(c.getName());
                logger.debug("Registering a bean for route class {}",
                        c.getName());
                AbstractBeanDefinition beanDefinition = createPrototypeBeanDefinition(
                        c);
                beanFactory.registerBeanDefinition(c.getName(), beanDefinition);

                // Layouts classes are instantiated programmatically, and they
                // might need to be
                // managed by Spring (e.g. because of @PostConstruct annotated
                // methods)
                Set<Class<? extends RouterLayout>> definedLayouts = new HashSet<>();
                if (c.isAnnotationPresent(Route.class)) {
                    definedLayouts.add(c.getAnnotation(Route.class).layout());
                }
                if (c.isAnnotationPresent(RouteAlias.class)) {
                    definedLayouts
                            .add(c.getAnnotation(RouteAlias.class).layout());
                } else if (c.isAnnotationPresent(RouteAlias.Container.class)) {
                    for (RouteAlias alias : c
                            .getAnnotation(RouteAlias.Container.class)
                            .value()) {
                        definedLayouts.add(alias.layout());
                    }
                }
                definedLayouts.removeIf(
                        layout -> registeredClasses.contains(layout.getName())
                                || layout == RouterLayout.class
                                || UI.class.isAssignableFrom(layout));
                for (Class<? extends RouterLayout> layout : definedLayouts) {
                    beanFactory.registerBeanDefinition(layout.getName(),
                            createPrototypeBeanDefinition(layout));
                    registeredClasses.add(layout.getName());
                }

            }
        }

        beanFactory.registerBeanDefinition(markerBeanName, BeanDefinitionBuilder
                .rootBeanDefinition(Marker.class).getBeanDefinition());

    }

    private static AbstractBeanDefinition createPrototypeBeanDefinition(
            Class<?> c) {
        return BeanDefinitionBuilder.rootBeanDefinition(c).setScope("prototype")
                .getBeanDefinition();
    }

    // Visible for testing
    Collection<Class<?>> getRouteTypesFor(String packageName) {
        return getAnnotatedClasses(packageName, Route.class, RouteAlias.class,
                RouteAlias.Container.class, Layout.class);
    }

    /**
     * Registers what a JavaScript definition needs at runtime: the dynamic
     * proxy Flow creates for the interface, which a native image only builds
     * for a proxy that is known at build time, and reflection on the interface
     * and the interfaces it extends, which is how the annotations it is
     * validated against and the generic return types of its methods are read.
     * The snippet types its methods return get a proxy too, and reflection on
     * the snippet type and the interfaces it extends, which is how the check
     * that a snippet type declares no methods, inherited ones included, and its
     * {@code @JsFunctionParameterNames} names are read. The types that its
     * typed results are converted to are registered for Jackson.
     */
    private void registerJsDefinition(RuntimeHints hints,
            Class<?> definitionType) {
        hints.proxies().registerJdkProxy(definitionType);
        registerInterfaceHierarchy(hints, definitionType);
        for (Method method : definitionType.getMethods()) {
            Class<?> returnType = method.getReturnType();
            if (JsDefinitionProxy.isApplicationSnippetType(returnType)) {
                hints.proxies().registerJdkProxy(returnType);
                registerInterfaceHierarchy(hints, returnType);
            }
        }
        Set<Class<?>> resultTypes = getJsResultTypes(definitionType);
        if (!resultTypes.isEmpty()) {
            new BindingReflectionHintsRegistrar().registerReflectionHints(
                    hints.reflection(), resultTypes.toArray(new Class[0]));
        }
    }

    private static void registerInterfaceHierarchy(RuntimeHints hints,
            Class<?> type) {
        hints.reflection().registerType(type,
                MemberCategory.INVOKE_PUBLIC_METHODS);
        for (Class<?> superInterface : type.getInterfaces()) {
            registerInterfaceHierarchy(hints, superInterface);
        }
    }

    private static Set<Class<?>> getJsResultTypes(Class<?> definitionType) {
        Set<Class<?>> types = new HashSet<>();
        for (Method method : definitionType.getMethods()) {
            if (method.getReturnType() == JavaScriptResult.class) {
                collectDecodedTypes(ResolvableType
                        .forMethodReturnType(method, definitionType)
                        .getGeneric(0), types);
            }
        }
        return types;
    }

    /**
     * Collects the classes in a type that Jackson decodes through reflection,
     * including the type arguments and array components within it, such as
     * {@code Person} in {@code List<Person>}.
     */
    private static void collectDecodedTypes(ResolvableType type,
            Set<Class<?>> types) {
        if (type.isArray()) {
            collectDecodedTypes(type.getComponentType(), types);
            return;
        }
        Class<?> resolved = type.resolve();
        if (resolved == null) {
            // Not bound to a type, which the definition check refuses
            return;
        }
        if (isDecodedThroughReflection(resolved)) {
            types.add(resolved);
        }
        for (ResolvableType generic : type.getGenerics()) {
            collectDecodedTypes(generic, types);
        }
    }

    private void registerResources(RuntimeHints hints, Class<?> c) {
        if (c.getCanonicalName() == null) {
            // See
            // https://github.com/spring-projects/spring-framework/issues/29774
            return;
        }
        hints.resources().registerType(c);
    }

    private void registerType(RuntimeHints hints, Class<?> c) {
        if (c.getCanonicalName() == null) {
            // See
            // https://github.com/spring-projects/spring-framework/issues/29774
            return;
        }
        MemberCategory[] memberCategories = MemberCategory.values();
        hints.reflection().registerType(c, memberCategories);
        // Resource hints are needed for ClassPathScanner in
        // VaadinServletContextInitializer to discover classes at runtime
        // in native builds (GraalVM)
        registerResources(hints, c);
    }

    // List taken from AwtProcessor in Quarkus AWT extension
    private static String[] getJNIClassesForPWA() {
        return new String[] { "com.sun.imageio.plugins.jpeg.JPEGImageReader",
                "com.sun.imageio.plugins.jpeg.JPEGImageWriter",
                "java.awt.GraphicsEnvironment", "java.awt.AlphaComposite",
                "java.awt.Color", "java.awt.color.CMMException",
                "java.awt.color.ColorSpace", "java.awt.color.ICC_ColorSpace",
                "java.awt.color.ICC_Profile", "java.awt.color.ICC_ProfileGray",
                "java.awt.color.ICC_ProfileRGB", "java.awt.Composite",
                "java.awt.geom.AffineTransform", "java.awt.geom.GeneralPath",
                "java.awt.geom.Path2D", "java.awt.geom.Path2D$Float",
                "java.awt.geom.Point2D$Float",
                "java.awt.geom.Rectangle2D$Float",
                "java.awt.image.AffineTransformOp",
                "java.awt.image.BandedSampleModel",
                "java.awt.image.BufferedImage", "java.awt.image.ColorModel",
                "java.awt.image.ComponentColorModel",
                "java.awt.image.ComponentSampleModel",
                "java.awt.image.ConvolveOp", "java.awt.image.DirectColorModel",
                "java.awt.image.IndexColorModel", "java.awt.image.Kernel",
                "java.awt.image.MultiPixelPackedSampleModel",
                "java.awt.image.PackedColorModel",
                "java.awt.image.PixelInterleavedSampleModel",
                "java.awt.image.Raster", "java.awt.image.SampleModel",
                "java.awt.image.SinglePixelPackedSampleModel",
                "java.awt.Insets", "java.awt.Rectangle",
                "java.awt.Transparency", "java.awt.Toolkit",
                "javax.imageio.IIOException",
                "javax.imageio.plugins.jpeg.JPEGHuffmanTable",
                "javax.imageio.plugins.jpeg.JPEGQTable",
                "sun.awt.image.BufImgSurfaceData",
                "sun.awt.image.BufImgSurfaceData$ICMColorData",
                "sun.awt.image.ByteBandedRaster",
                "sun.awt.image.ByteComponentRaster",
                "sun.awt.image.ByteInterleavedRaster",
                "sun.awt.image.BytePackedRaster",
                "sun.awt.image.DataBufferNative",
                "sun.awt.image.GifImageDecoder",
                "sun.awt.image.ImageRepresentation", "sun.awt.image.ImagingLib",
                "sun.awt.image.IntegerComponentRaster",
                "sun.awt.image.IntegerInterleavedRaster",
                "sun.awt.image.ShortBandedRaster",
                "sun.awt.image.ShortComponentRaster",
                "sun.awt.image.ShortInterleavedRaster",
                "sun.awt.image.SunWritableRaster",
                "sun.awt.image.WritableRasterNative", "sun.awt.SunHints",
                "sun.font.CharToGlyphMapper", "sun.font.Font2D",
                "sun.font.FontConfigManager",
                "sun.font.FontConfigManager$FcCompFont",
                "sun.font.FontConfigManager$FontConfigFont",
                "sun.font.FontConfigManager$FontConfigInfo",
                "sun.font.FontManagerNativeLibrary", "sun.font.FontStrike",
                "sun.font.FreetypeFontScaler", "sun.font.GlyphLayout",
                "sun.font.GlyphLayout$EngineRecord",
                "sun.font.GlyphLayout$GVData",
                "sun.font.GlyphLayout$LayoutEngine",
                "sun.font.GlyphLayout$LayoutEngineFactory",
                "sun.font.GlyphLayout$LayoutEngineKey",
                "sun.font.GlyphLayout$SDCache",
                "sun.font.GlyphLayout$SDCache$SDKey", "sun.font.GlyphList",
                "sun.font.PhysicalStrike", "sun.font.StrikeMetrics",
                "sun.font.TrueTypeFont", "sun.font.Type1Font",
                "sun.java2d.cmm.lcms.LCMS",
                "sun.java2d.cmm.lcms.LCMSImageLayout",
                "sun.java2d.cmm.lcms.LCMSProfile",
                "sun.java2d.cmm.lcms.LCMSTransform",
                "sun.java2d.DefaultDisposerRecord", "sun.java2d.Disposer",
                "sun.java2d.InvalidPipeException", "sun.java2d.NullSurfaceData",
                "sun.java2d.SurfaceData", "sun.java2d.loops.Blit",
                "sun.java2d.loops.BlitBg", "sun.java2d.loops.CompositeType",
                "sun.java2d.loops.DrawGlyphList",
                "sun.java2d.loops.DrawGlyphListAA",
                "sun.java2d.loops.DrawGlyphListLCD",
                "sun.java2d.loops.DrawLine",
                "sun.java2d.loops.DrawParallelogram",
                "sun.java2d.loops.DrawPath", "sun.java2d.loops.DrawPolygons",
                "sun.java2d.loops.DrawRect",
                "sun.java2d.loops.FillParallelogram",
                "sun.java2d.loops.FillPath", "sun.java2d.loops.FillRect",
                "sun.java2d.loops.FillSpans",
                "sun.java2d.loops.GraphicsPrimitive",
                "sun.java2d.loops.GraphicsPrimitiveMgr",
                "sun.java2d.loops.MaskBlit", "sun.java2d.loops.MaskFill",
                "sun.java2d.loops.ScaledBlit", "sun.java2d.loops.SurfaceType",
                "sun.java2d.loops.TransformHelper",
                "sun.java2d.loops.XORComposite",
                "sun.java2d.pipe.BufferedMaskBlit",
                "sun.java2d.pipe.GlyphListPipe", "sun.java2d.pipe.Region",
                "sun.java2d.pipe.RegionIterator",
                "sun.java2d.pipe.ShapeSpanIterator",
                "sun.java2d.pipe.SpanClipRenderer",
                "sun.java2d.pipe.SpanIterator", "sun.java2d.pipe.ValidatePipe",
                "sun.java2d.SunGraphics2D" };
    }

    // Visible for testing
    Collection<Class<?>> getAnnotatedClasses(String basePackage,
            Class<?>... annotations) {
        ClassPathScanningCandidateComponentProvider scanner = new ClassPathScanningCandidateComponentProvider(
                false);

        for (Class<?> annotation : annotations) {
            scanner.addIncludeFilter(new AnnotationTypeFilter(
                    (Class<? extends Annotation>) annotation));
        }

        return loadCandidates(scanner, basePackage);
    }

    // Visible for testing
    Collection<Class<?>> getJsDefinitionTypes(String basePackage,
            ResourceLoader resourceLoader) {
        // A JavaScript definition is an interface, which the scanner leaves
        // out by default as it only accepts what can be instantiated
        ClassPathScanningCandidateComponentProvider scanner = new ClassPathScanningCandidateComponentProvider(
                false) {
            @Override
            protected boolean isCandidateComponent(
                    AnnotatedBeanDefinition beanDefinition) {
                // Independence is what the default check keeps, and a local
                // interface has no canonical name to register a hint for
                return beanDefinition.getMetadata().isInterface()
                        && beanDefinition.getMetadata().isIndependent();
            }
        };
        scanner.setResourceLoader(resourceLoader);
        scanner.addIncludeFilter(new AnnotationTypeFilter(JsDefinition.class));

        return loadCandidates(scanner, basePackage);
    }

    // Visible for testing
    Collection<Class<?>> getSubtypesOf(String basePackage,
            Class<?> parentType) {
        ClassPathScanningCandidateComponentProvider scanner = new ClassPathScanningCandidateComponentProvider(
                false);
        scanner.addIncludeFilter(new AssignableTypeFilter(parentType));

        Set<Class<?>> result = loadCandidates(scanner, basePackage);
        result.remove(parentType);
        return result;
    }

    /**
     * Loads the classes a scan of the given package found, leaving out what the
     * class loader can not load.
     * <p>
     * The classes are not initialized, so that a static initializer of an
     * application or add-on class does not run during the AOT build. A class
     * that still fails to load, for example because an optional dependency of
     * an add-on is missing, is skipped instead of failing the build.
     */
    private Set<Class<?>> loadCandidates(
            ClassPathScanningCandidateComponentProvider scanner,
            String basePackage) {
        ClassLoader classLoader = scanner.getResourceLoader().getClassLoader();
        Set<Class<?>> result = new HashSet<>();
        for (BeanDefinition bd : scanner.findCandidateComponents(basePackage)) {
            try {
                result.add(Class.forName(bd.getBeanClassName(), false,
                        classLoader));
            } catch (ClassNotFoundException | LinkageError e) {
                logger.warn("Could not load class {}", bd.getBeanClassName(),
                        e);
            }
        }
        return result;
    }

}
