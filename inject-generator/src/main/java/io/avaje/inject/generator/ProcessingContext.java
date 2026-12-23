package io.avaje.inject.generator;

import static io.avaje.inject.generator.APContext.asTypeElement;
import static io.avaje.inject.generator.APContext.elements;
import static io.avaje.inject.generator.APContext.filer;
import static io.avaje.inject.generator.APContext.logError;
import static io.avaje.inject.generator.APContext.logNote;
import static io.avaje.inject.generator.APContext.logWarn;
import static io.avaje.inject.generator.APContext.typeElement;
import static io.avaje.inject.generator.APContext.types;
import static java.util.stream.Collectors.toSet;

import java.io.BufferedReader;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.LineNumberReader;
import java.nio.file.NoSuchFileException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;

import javax.annotation.processing.FilerException;
import javax.lang.model.element.Element;
import javax.lang.model.element.ModuleElement;
import javax.lang.model.element.PackageElement;
import javax.lang.model.element.TypeElement;
import javax.lang.model.type.TypeMirror;
import javax.tools.FileObject;
import javax.tools.StandardLocation;

final class ProcessingContext {

  private static final String EVENTS_SPI = "io.avaje.inject.events.spi.ObserverManagerPlugin";
  private static final String HTTP_REQUEST_FACTORY_WRITER = "io/avaje/http/generator/core/RequestFactoryWriter.class";
  private static final ThreadLocal<Ctx> CTX = ThreadLocal.withInitial(Ctx::new);
  // the avaje provides maven plugin provides these after compilation when applicable
  private static final Set<String> AVAJE_PROVIDED_PLUGIN =
      Set.of("io.avaje.jsonb.plugin", "io.avaje.validation.plugin", "io.avaje.validation.http");

  private ProcessingContext() {}

  static final class Ctx {
    private final Set<String> uniqueModuleNames = new HashSet<>();
    private final Set<String> providedTypes = new HashSet<>();
    private final Map<String, String> importedProtoTypes = new HashMap<>();
    private final Set<String> optionalTypes = new LinkedHashSet<>();
    private final Map<String, AspectImportPrism> aspectImportPrisms = new HashMap<>();
    private final List<ModuleData> modules = new ArrayList<>();
    private final List<ModuleData> externalModules = new ArrayList<>();
    private final List<TypeElement> delayQueue = new ArrayList<>();
    private final Set<String> spiServices = new TreeSet<>();
    private final Set<String> externalSpi = new TreeSet<>();
    private final Set<String> aspectClasses = new TreeSet<>();
    private final Set<Element> testModulesElements = new LinkedHashSet<>();
    private final Map<String, String> importedComponentPkg = new HashMap<>();
    private final boolean hasProvidesPlugin = hasProvidesPlugin();
    private final boolean httpRequestFactory = hasHttpRequestFactory();
    private final AllScopes scopes = new AllScopes();
    private boolean processingOver;
    private boolean strictWiring;
    private boolean interweave;
    private final boolean mergeServices =
        APContext.getOption("mergeServices").map(Boolean::valueOf).orElse(true);

    void registerProvidedTypes(Set<String> moduleFileProvided) {
      ExternalProvider.registerModuleProvidedTypes(providedTypes);
      providedTypes.addAll(moduleFileProvided);
    }

    private static boolean hasHttpRequestFactory() {
      return ProcessingContext.class.getClassLoader().getResource(HTTP_REQUEST_FACTORY_WRITER) != null;
    }

    private static boolean hasProvidesPlugin() {
      try {
        return APContext.getBuildResource("avaje-plugin-exists.txt").toFile().exists();
      } catch (Exception e) {
        return false;
      }
    }
  }

  static boolean httpRequestFactory() {
    return CTX.get().httpRequestFactory;
  }

  static void registerProvidedTypes(Set<String> moduleFileProvided) {
    CTX.get().registerProvidedTypes(moduleFileProvided);
  }

  private static void addEventSPI() {
    try {
      if (typeElement(EVENTS_SPI) != null || Class.forName(EVENTS_SPI) != null) {
        addExternalInjectSPI(EVENTS_SPI);
      }
    } catch (final ClassNotFoundException e) {
      // nothing
    }
  }

  static String loadMetaInfServices() {
    return loadMetaInf(Constants.META_INF_SPI).stream()
        .filter(ProcessingContext::isInjectModule)
        .findFirst()
        .orElse(null);
  }

  private static boolean isInjectModule(String spi) {
    var moduleType = APContext.typeElement(spi);
    return moduleType != null && moduleType.getInterfaces().stream()
      .map(TypeMirror::toString)
      .anyMatch(s -> s.contains("AvajeModule"));
  }

  static List<String> loadMetaInfCustom() {
    return loadMetaInf(Constants.META_INF_CUSTOM);
  }

  private static List<String> loadMetaInf(String fullName) {
    try {
      final var fileObject = filer().getResource(StandardLocation.CLASS_OUTPUT, "", fullName);
      if (fileObject != null) {
        final List<String> lines = new ArrayList<>();
        final var reader = fileObject.openReader(true);
        final var lineReader = new LineNumberReader(reader);
        String line;
        while ((line = lineReader.readLine()) != null) {
          line = line.trim();
          if (!line.isEmpty()) {
            lines.add(line);
          }
        }
        return lines;
      }

    } catch (FileNotFoundException | NoSuchFileException e) {
      // logDebug("no services file yet");
    } catch (final FilerException e) {
      logNote("FilerException reading services file");
    } catch (final Exception e) {
      logWarn("Error reading services file: %s", e.getMessage());
    }
    return Collections.emptyList();
  }

  static AllScopes allScopes() {
    return CTX.get().scopes;
  }

  static void addAspectClass(String typeName) {
    CTX.get().aspectClasses.add(typeName);
  }

  static void addInjectSPI(String type) {
    CTX.get().spiServices.add(type);
  }

  static void addExternalInjectSPI(String type) {
    if (CTX.get().mergeServices) {
      CTX.get().externalSpi.add(type);
    }
  }

  static FileObject createMetaInfWriterFor(String interfaceType) throws IOException {
    return filer().createResource(StandardLocation.CLASS_OUTPUT, "", interfaceType);
  }

  static TypeElement elementMaybe(String rawType) {
    if (rawType == null) {
      return null;
    }
    return elements().getTypeElement(rawType);
  }

  static TypeElement asElement(TypeMirror returnType) {
    final var wrapper = PrimitiveUtil.wrap(returnType.toString());
    return wrapper == null ? asTypeElement(returnType) : typeElement(wrapper);
  }

  static boolean isUncheckedException(TypeMirror returnType) {
    final var runtime = typeElement("java.lang.RuntimeException").asType();
    return types().isSubtype(returnType, runtime);
  }

  static void addModule(String moduleFullName) {
    if (moduleFullName != null) {
      CTX.get().uniqueModuleNames.add(moduleFullName);
    }
  }

  static boolean isDuplicateModule(String moduleFullName) {
    return CTX.get().uniqueModuleNames.contains(moduleFullName);
  }

  static boolean externallyProvided(String type) {
    return CTX.get().providedTypes.contains(type) || CTX.get().optionalTypes.contains(type);
  }

  /**
   * Register the type of the element as externally provided (as per {@code @External}).
   */
  static void addExternalType(Element e) {
    var type = UType.parse(e.asType());
    type = "java.util.List".equals(type.mainType()) ? type.param0() : type;
    addOptionalType(type.fullWithoutAnnotations(), Util.named(e));
    addOptionalType(type.fullWithoutAnnotations(), null);
  }

  static void addOptionalType(String paramType, String name) {
    if (!CTX.get().providedTypes.contains(paramType)) {
      CTX.get().optionalTypes.add(Util.addQualifierSuffixTrim(name, ProcessorUtils.trimAnnotations(paramType)));
    }
  }

  static void addImportedKind(TypeElement element, String kind) {
    CTX.get().importedProtoTypes.put(element.getQualifiedName().toString(), kind);
  }

  static boolean isImportedPrototype(TypeElement element) {
    return "prototype".equalsIgnoreCase(importedTypeKind(element));
  }

  static boolean isImportedLazy(TypeElement element) {
    return "lazy".equalsIgnoreCase(importedTypeKind(element));
  }

  private static String importedTypeKind(TypeElement element) {
    return CTX.get().importedProtoTypes.get(element.getQualifiedName().toString());
  }

  static void addImportedAspects(Map<String, AspectImportPrism> importedMap) {
    CTX.get().aspectImportPrisms.putAll(importedMap);
  }

  static void validateModule() {
    APContext.moduleInfoReader()
        .ifPresent(
            reader ->
                reader.validateServices(
                    "io.avaje.inject.spi.InjectExtension", CTX.get().spiServices));
  }

  static Optional<AspectImportPrism> getImportedAspect(String type) {
    return Optional.ofNullable(CTX.get().aspectImportPrisms.get(type));
  }

  static Set<TypeElement> delayedElements() {
    var set =
      CTX.get().delayQueue.stream()
        .map(t -> t.getQualifiedName().toString())
        .map(APContext::typeElement)
        .collect(toSet());
    CTX.get().delayQueue.clear();
    return set;
  }

  static boolean delayUntilNextRound(TypeElement element) {
    return CTX.get().delayQueue.add(element);
  }

  static void addTestModulesElement(Element element) {
    CTX.get().testModulesElements.add(element);
  }

  static Set<Element> testModulesElements() {
    return CTX.get().testModulesElements;
  }

  static void clear() {
    CTX.remove();
    APContext.clear();
  }

  static void addModule(ModuleData module) {
    CTX.get().modules.add(module);
  }

  static void addExternalModule(ModuleData module) {
    CTX.get().externalModules.add(module);
    CTX.get().modules.add(module);
  }

  static List<ModuleData> externalModules() {
    return CTX.get().externalModules;
  }

  static List<ModuleData> modules() {
    return CTX.get().modules;
  }

  static void strictWiring(boolean strictWiring) {
    CTX.get().strictWiring = strictWiring;
  }

  static boolean strictWiring() {
    return CTX.get().strictWiring;
  }

  static void interweave(boolean interweave) {
    CTX.get().interweave = interweave;
  }

  static boolean interweave() {
    return CTX.get().interweave;
  }

  static void processingOver(boolean over) {
    CTX.get().processingOver = over;
  }

  static boolean processingOver() {
    return CTX.get().processingOver;
  }

  static void writeSPIServicesFile() {
    addEventSPI();
    readExistingMetaInfServices();
    CTX.get()
        .externalSpi
        .removeIf(s -> APContext.moduleInfoReader().isPresent() && !isOnModulePath(s));
    CTX.get().externalSpi.removeAll(CTX.get().uniqueModuleNames);
    if (CTX.get().spiServices.isEmpty() && CTX.get().externalSpi.isEmpty()) {
      // no services to register
      return;
    }
    try {
      FileObject jfo = createMetaInfWriterFor(Constants.META_INF_SPI);
      if (jfo != null) {
        var writer = new Append(jfo.openWriter());
        CTX.get().externalSpi.addAll(CTX.get().spiServices);
        for (var service : CTX.get().externalSpi) {
          writer.append(service).eol();
        }
        writer.close();
      }
    } catch (IOException e) {
      logError("Failed to write services file %s", e.getMessage());
    }
  }

  static void writeNativeImageReflectConfig(String modulePackage) {
    final var aspectClasses = CTX.get().aspectClasses;
    if (aspectClasses.isEmpty()) {
      return;
    }
    if (modulePackage == null || modulePackage.isEmpty()) {
      modulePackage = "io.avaje.inject.native";
    }
    try {
      String reflectConfigPath = Constants.META_INF_NATIVE_IMAGE.replace("${package}", modulePackage);
      final FileObject fo = createMetaInfWriterFor(reflectConfigPath);
      if (fo != null) {
        final var writer = new Append(fo.openWriter());
        writer.append("[").eol();
        boolean first = true;
        for (String cls : aspectClasses) {
          if (!first) {
            writer.append(",").eol();
          }
          writer.append("  {\"name\": \"%s\", \"allDeclaredMethods\": true}", cls);
          first = false;
        }
        writer.eol().append("]").eol();
        writer.close();
      }
    } catch (IOException e) {
      logError("Failed to write reflect-config.json %s", e.getMessage());
    }
  }

  private static boolean isOnModulePath(String service) {
    var module =
      Optional.ofNullable(APContext.typeElement(service))
        .map(APContext.elements()::getModuleOf)
        .map(ModuleElement::getQualifiedName)
        .map(Object::toString);

    return module.isPresent()
      && (CTX.get().hasProvidesPlugin && AVAJE_PROVIDED_PLUGIN.contains(module.orElseThrow())
      || module
      .map(APContext.moduleInfoReader().orElseThrow()::containsOnModulePath)
      .orElseThrow());
  }

  private static void readExistingMetaInfServices() {
    try (final var file =
           APContext.filer()
             .getResource(StandardLocation.CLASS_OUTPUT, "", Constants.META_INF_SPI)
             .toUri()
             .toURL()
             .openStream();
         final var buffer = new BufferedReader(new InputStreamReader(file));) {

      String line;
      while ((line = buffer.readLine()) != null) {
        line.replaceAll("\\s", "")
          .replace(",", "\n")
          .lines()
          .forEach(ProcessingContext::addExternalInjectSPI);
      }
    } catch (Exception e) {
      // not a critical error
    }
  }

  static void registerExternalProvidedTypes(ScopeInfo scopeInfo) {
    ExternalProvider.scanAllInjectPlugins(scopeInfo);
    ExternalProvider.scanAllAvajeModules(CTX.get().providedTypes);
  }

  static void addComponentImportPkg(String type, Element element) {
    CTX.get().importedComponentPkg.put(type, importPkg(element));
  }

  static String importPkg(Element element) {
    if (element instanceof ModuleElement) {
      return element.getEnclosedElements().stream()
        .filter(PackageElement.class::isInstance)
        .map(e -> ((PackageElement) e).getQualifiedName().toString())
        .findFirst()
        .orElse("");
    } else if (element instanceof PackageElement) {
      return ((PackageElement) element).getQualifiedName().toString();
    } else {
      return APContext.elements().getPackageOf(element).getQualifiedName().toString();
    }
  }

  static String importedPkg(String type) {
    return CTX.get().importedComponentPkg.get(type);
  }
}
