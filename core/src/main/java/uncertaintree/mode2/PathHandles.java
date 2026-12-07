package uncertaintree.mode2;

import java.util.List;
import java.util.function.Function;
import org.eclipse.emf.ecore.EAttribute;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.EReference;
import org.eclipse.emf.ecore.EStructuralFeature;

/**
 * Handles for elements that the backend's own handle scheme cannot name (in UncertainTree: elements
 * without an {@code id}, e.g. the CAD parameters that the CPRs create and find by name). A path
 * handle is the backend handle of the nearest container that has one, followed by one step per
 * containment level: {@code feature[name=VALUE]} if the element has a name that is unique among
 * its siblings, else {@code feature.INDEX}. Example:
 * {@code http://vitruv.tools/cad/model::Namespace::id3_front_brake_disc >> parameters[name=Diameter]}.
 * A name step survives the insertion or removal of siblings, an index step does not.
 */
public final class PathHandles {
    public static final String STEP = " >> ";

    private PathHandles() {}

    /** The backend handle of o if it has one (backendHandle returns it; null or an exception = none), else a path handle. */
    public static String create(EObject o, Function<EObject, String> backendHandle) {
        String own = tryHandle(o, backendHandle);
        if (own != null) {
            return own;
        }
        EObject container = o.eContainer();
        if (container == null) {
            throw new IllegalArgumentException("no handle for root element " + o.eClass().getName());
        }
        EReference feature = o.eContainmentFeature();
        String step;
        if (!feature.isMany()) {
            step = feature.getName();
        } else {
            List<?> siblings = (List<?>) container.eGet(feature);
            String name = name(o);
            long sameName = name == null ? 0 : siblings.stream().filter(s -> name.equals(name((EObject) s))).count();
            step = sameName == 1 && !name.contains("]")
                    ? feature.getName() + "[name=" + name + "]"
                    : feature.getName() + "." + siblings.indexOf(o);
        }
        return create(container, backendHandle) + STEP + step;
    }

    /** The element of a handle made by {@link #create}; base resolves a backend handle. Null if a step finds nothing. */
    public static EObject resolve(String handle, Function<String, EObject> base) {
        String[] parts = handle.split(java.util.regex.Pattern.quote(STEP));
        EObject current = base.apply(parts[0]);
        for (int i = 1; i < parts.length && current != null; i++) {
            current = step(current, parts[i]);
        }
        return current;
    }

    public static boolean isPath(String handle) {
        return handle.contains(STEP);
    }

    private static EObject step(EObject container, String step) {
        int bracket = step.indexOf("[name=");
        int dot = step.lastIndexOf('.');
        String featureName = bracket >= 0 ? step.substring(0, bracket) : dot >= 0 ? step.substring(0, dot) : step;
        EStructuralFeature feature = container.eClass().getEStructuralFeature(featureName);
        if (!(feature instanceof EReference)) {
            return null;
        }
        Object value = container.eGet(feature);
        if (!feature.isMany()) {
            return (EObject) value;
        }
        List<?> children = (List<?>) value;
        if (bracket >= 0) {
            String name = step.substring(bracket + "[name=".length(), step.length() - 1);
            EObject found = null;
            for (Object c : children) {
                if (name.equals(name((EObject) c))) {
                    if (found != null) {
                        return null; // no longer unique
                    }
                    found = (EObject) c;
                }
            }
            return found;
        }
        int index = Integer.parseInt(step.substring(dot + 1));
        return index >= 0 && index < children.size() ? (EObject) children.get(index) : null;
    }

    private static String name(EObject o) {
        EStructuralFeature f = o.eClass().getEStructuralFeature("name");
        Object v = f instanceof EAttribute ? o.eGet(f) : null;
        return v instanceof String s && !s.isEmpty() ? s : null;
    }

    private static String tryHandle(EObject o, Function<EObject, String> backendHandle) {
        try {
            return backendHandle.apply(o);
        } catch (RuntimeException e) {
            return null;
        }
    }
}
