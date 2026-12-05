package uncertaintree.mode2;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.eclipse.emf.common.util.TreeIterator;
import org.eclipse.emf.ecore.EClass;
import org.eclipse.emf.ecore.EClassifier;
import org.eclipse.emf.ecore.EEnum;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.EPackage;
import org.eclipse.emf.ecore.resource.Resource;
import tools.vitruv.dsls.vitruvocl.pipeline.MetamodelWrapperInterface;

/**
 * VitruvOCL view of live, in-memory model roots (Mode 2, observed evaluation).
 *
 * <p>VitruvOCL's own {@code MetamodelWrapper} loads XMI files and {@code .ecore}
 * metamodels as dynamic packages; its {@code VsumWrapper} reads a whole VSUM. For Mode 2 the evaluator must instead see the
 * objects of the checked-out VSUM after propagation, whose attribute values carry
 * Galette tags (lost on XMI serialization), typed by the generated EPackages.
 */
public final class InMemoryMetamodelWrapper implements MetamodelWrapperInterface {
    private final Map<String, EPackage> packages = new LinkedHashMap<>();
    private final List<EObject> roots = new ArrayList<>();
    private final List<EObject> all = new ArrayList<>();
    /** allInstances per EClass; the wrapper sees one fixed model state, so the cache is exact. */
    private final Map<EClass, List<EObject>> instancesCache = new java.util.HashMap<>();

    /** @param packages metamodel name as used in OCL (e.g. {@code cad}) to generated EPackage */
    public InMemoryMetamodelWrapper(Map<String, EPackage> packages, Collection<Resource> resources) {
        this.packages.putAll(packages);
        for (Resource r : resources) {
            for (EObject root : r.getContents()) {
                roots.add(root);
                all.add(root);
                for (TreeIterator<EObject> it = root.eAllContents(); it.hasNext(); ) {
                    all.add(it.next());
                }
            }
        }
    }

    @Override
    public EClass resolveEClass(String metamodel, String className) {
        EPackage p = packages.get(metamodel);
        if (p == null) {
            return null;
        }
        EClassifier c = p.getEClassifier(className);
        return c instanceof EClass ? (EClass) c : null;
    }

    @Override
    public EClass resolveEClassByShortName(String className) {
        for (EPackage p : packages.values()) {
            EClassifier c = p.getEClassifier(className);
            if (c instanceof EClass) {
                return (EClass) c;
            }
        }
        return null;
    }

    @Override
    public List<EObject> getAllInstances(EClass eClass) {
        List<EObject> cached = instancesCache.get(eClass);
        if (cached != null) {
            return cached;
        }
        List<EObject> result = new ArrayList<>();
        for (EObject o : all) {
            if (eClass.isSuperTypeOf(o.eClass())) {
                result.add(o);
            }
        }
        instancesCache.put(eClass, result);
        return result;
    }

    @Override
    public Set<String> getAvailableMetamodels() {
        return packages.keySet();
    }

    @Override
    public String getInstanceNameByIndex(int index) {
        return index >= 0 && index < roots.size() ? roots.get(index).eClass().getName() + "#" + index : "?";
    }

    @Override
    public List<EObject> getAllRootObjects() {
        return roots;
    }

    @Override
    public EObject getContextObjectByIndex(int index) {
        return index >= 0 && index < roots.size() ? roots.get(index) : null;
    }

    @Override
    public EEnum resolveEEnum(String enumName) {
        for (EPackage p : packages.values()) {
            for (EClassifier c : p.getEClassifiers()) {
                if (c instanceof EEnum e && e.getName().equals(enumName)) {
                    return e;
                }
            }
        }
        return null;
    }

    @Override
    public String getSourceFileForInstance(EObject instance) {
        Resource r = instance.eResource();
        return r == null || r.getURI() == null ? null : r.getURI().lastSegment();
    }

    /** No correspondences: the UncertainTree constraints do not navigate them (VitruvOCL's {@code VsumWrapper} would). */
    @Override
    public Set<EObject> getCorrespondingObjects(EObject source) {
        return Set.of();
    }

    @Override
    public boolean correspondenceHasTag(EObject obj1, EObject obj2, String tag) {
        return false;
    }
}
