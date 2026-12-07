package uncertaintree.mode2;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

import java.util.List;
import org.eclipse.emf.ecore.EAttribute;
import org.eclipse.emf.ecore.EClass;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.EPackage;
import org.eclipse.emf.ecore.EReference;
import org.eclipse.emf.ecore.EcoreFactory;
import org.eclipse.emf.ecore.EcorePackage;
import org.eclipse.emf.ecore.util.EcoreUtil;
import org.junit.jupiter.api.Test;

/** Path handles on a small dynamic model: a namespace with an id, parameters with names only. */
class PathHandlesTest {
    private final EClass namespace = EcoreFactory.eINSTANCE.createEClass();
    private final EClass parameter = EcoreFactory.eINSTANCE.createEClass();
    private final EReference parameters = EcoreFactory.eINSTANCE.createEReference();

    PathHandlesTest() {
        EPackage p = EcoreFactory.eINSTANCE.createEPackage();
        p.setName("cad");
        p.setNsURI("http://example.org/cad");
        namespace.setName("Namespace");
        parameter.setName("Parameter");
        attribute(namespace, "id");
        attribute(parameter, "id");
        attribute(parameter, "name");
        parameters.setName("parameters");
        parameters.setEType(parameter);
        parameters.setContainment(true);
        parameters.setUpperBound(-1);
        namespace.getEStructuralFeatures().add(parameters);
        p.getEClassifiers().addAll(List.of(namespace, parameter));
    }

    private static void attribute(EClass c, String name) {
        EAttribute a = EcoreFactory.eINSTANCE.createEAttribute();
        a.setName(name);
        a.setEType(EcorePackage.Literals.ESTRING);
        c.getEStructuralFeatures().add(a);
    }

    private EObject param(EObject ns, String name) {
        EObject o = EcoreUtil.create(parameter);
        if (name != null) {
            o.eSet(parameter.getEStructuralFeature("name"), name);
        }
        @SuppressWarnings("unchecked")
        List<EObject> list = (List<EObject>) ns.eGet(parameters);
        list.add(o);
        return o;
    }

    private static String byId(EObject o) {
        Object id = o.eGet(o.eClass().getEStructuralFeature("id"));
        if (id == null) {
            throw new IllegalArgumentException("null id");
        }
        return o.eClass().getName() + "::" + id;
    }

    @Test
    void nameStepSurvivesNewSiblings() {
        EObject ns = EcoreUtil.create(namespace);
        ns.eSet(namespace.getEStructuralFeature("id"), "disc");
        EObject diameter = param(ns, "Diameter");
        String h = PathHandles.create(diameter, PathHandlesTest::byId);
        assertEquals("Namespace::disc >> parameters[name=Diameter]", h);
        @SuppressWarnings("unchecked")
        List<EObject> list = (List<EObject>) ns.eGet(parameters);
        list.add(0, EcoreUtil.create(parameter)); // a sibling in front
        assertSame(diameter, PathHandles.resolve(h, b -> b.equals("Namespace::disc") ? ns : null));
        assertEquals("Namespace::disc", PathHandles.create(ns, PathHandlesTest::byId));
    }

    @Test
    void indexStepForUnnamedOrAmbiguousElements() {
        EObject ns = EcoreUtil.create(namespace);
        ns.eSet(namespace.getEStructuralFeature("id"), "disc");
        param(ns, "Diameter");
        EObject second = param(ns, "Diameter");
        EObject unnamed = param(ns, null);
        assertEquals("Namespace::disc >> parameters.1", PathHandles.create(second, PathHandlesTest::byId));
        String h = PathHandles.create(unnamed, PathHandlesTest::byId);
        assertEquals("Namespace::disc >> parameters.2", h);
        assertSame(unnamed, PathHandles.resolve(h, b -> ns));
        assertNull(PathHandles.resolve("Namespace::disc >> parameters[name=Diameter]", b -> ns), "ambiguous name");
        assertNull(PathHandles.resolve("Namespace::disc >> parameters[name=Missing]", b -> ns));
    }
}
