package uncertaintree.mode2.synthetic;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EAttribute;
import org.eclipse.emf.ecore.EClass;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.EPackage;
import org.eclipse.emf.ecore.EcoreFactory;
import org.eclipse.emf.ecore.EcorePackage;
import org.eclipse.emf.ecore.resource.Resource;
import org.eclipse.emf.ecore.resource.ResourceSet;
import org.eclipse.emf.ecore.resource.impl.ResourceSetImpl;
import org.eclipse.emf.ecore.util.EcoreUtil;
import org.eclipse.emf.ecore.xmi.impl.XMIResourceImpl;
import uncertaintree.mode2.Mode2Backend;
import uncertaintree.mode2.synthetic.prog.Prog;

/**
 * A Mode-2 backend without Vitruvius (layer D of docs/mode2-test-plan.md): one node with the
 * int sources x0, x1, the real attribute r0 and the derived reals y0..y2. A commit runs the
 * generated CPR on the node, evaluate runs the generated constraints. The nominal model is a
 * fixpoint of the CPR (built by running it once), as consistent snapshots are.
 */
public final class SyntheticBackend implements Mode2Backend {

    static final EPackage PKG;
    static final EClass NODE;
    static final EAttribute ID;
    static final EAttribute X0;
    static final EAttribute X1;
    static final EAttribute R0;
    static final EAttribute[] Y = new EAttribute[3];

    static {
        EcoreFactory f = EcoreFactory.eINSTANCE;
        PKG = f.createEPackage();
        PKG.setName("syn");
        PKG.setNsPrefix("syn");
        PKG.setNsURI("http://uncertaintree/mode2/synthetic");
        NODE = f.createEClass();
        NODE.setName("Node");
        PKG.getEClassifiers().add(NODE);
        ID = attr(f, "id", EcorePackage.Literals.ESTRING);
        ID.setID(true);
        X0 = attr(f, "x0", EcorePackage.Literals.EINT);
        X1 = attr(f, "x1", EcorePackage.Literals.EINT);
        R0 = attr(f, "r0", EcorePackage.Literals.EDOUBLE);
        for (int k = 0; k < 3; k++) {
            Y[k] = attr(f, "y" + k, EcorePackage.Literals.EDOUBLE);
        }
    }

    private static EAttribute attr(EcoreFactory f, String name, org.eclipse.emf.ecore.EDataType type) {
        EAttribute a = f.createEAttribute();
        a.setName(name);
        a.setEType(type);
        NODE.getEStructuralFeatures().add(a);
        return a;
    }

    /** Domain of one source: int bounds, or real bounds when real. */
    public static final class Domain {
        public final int lo;
        public final int hi;
        public final int nominal;

        public Domain(int lo, int hi, int nominal) {
            this.lo = lo;
            this.hi = hi;
            this.nominal = nominal;
        }
    }

    private final Prog prog;
    private final Domain d0;
    private final Domain d1;
    private final double r0;
    private final Resource nominal;
    private final List<String> names = new ArrayList<>();

    public SyntheticBackend(Prog prog, Domain d0, Domain d1, double r0) {
        this.prog = prog;
        this.d0 = d0;
        this.d1 = d1;
        this.r0 = r0;
        for (int k = 0; k < prog.constraints.size(); k++) {
            names.add("c" + k);
        }
        nominal = newResource();
        EObject n = EcoreUtil.create(NODE);
        n.eSet(ID, "n");
        n.eSet(X0, d0.nominal);
        n.eSet(X1, d1 == null ? 0 : d1.nominal);
        n.eSet(R0, r0);
        nominal.getContents().add(n);
        runCpr(n); // the nominal state is a fixpoint of the CPR
    }

    private static Resource newResource() {
        ResourceSet rs = new ResourceSetImpl();
        Resource r = new XMIResourceImpl(URI.createURI("synthetic:/model.xmi"));
        rs.getResources().add(r);
        return r;
    }

    /** Concrete evaluation for the oracle: the CPR on (x0, x1), then every constraint. */
    public Map<String, Boolean> concrete(int x0, int x1) {
        Prog.State s = new Prog.State();
        s.x0 = x0;
        s.x1 = x1;
        s.r0 = r0;
        prog.runCpr(s);
        Map<String, Boolean> v = new LinkedHashMap<>();
        for (int k = 0; k < prog.constraints.size(); k++) {
            v.put(names.get(k), prog.holds(k, s));
        }
        return v;
    }

    private static Prog.State read(EObject n) {
        Prog.State s = new Prog.State();
        s.x0 = (Integer) n.eGet(X0);
        s.x1 = (Integer) n.eGet(X1);
        s.r0 = (Double) n.eGet(R0);
        for (int k = 0; k < 3; k++) {
            s.y[k] = (Double) n.eGet(Y[k]);
        }
        return s;
    }

    private void runCpr(EObject n) {
        Prog.State s = read(n);
        prog.runCpr(s);
        for (int k = 0; k < 3; k++) {
            n.eSet(Y[k], s.y[k]);
        }
    }

    @Override
    public List<Annotation> annotations() {
        EObject n = nominal.getContents().get(0);
        List<Annotation> list = new ArrayList<>();
        list.add(new Annotation("u0", n, "x0", int.class, List.of(d0.lo, d0.hi)));
        if (d1 != null) {
            list.add(new Annotation("u1", n, "x1", int.class, List.of(d1.lo, d1.hi)));
        }
        return list;
    }

    @Override
    public Session checkout() {
        Resource copy = newResource();
        copy.getContents().add(EcoreUtil.copy(nominal.getContents().get(0)));
        return new Session() {
            @Override
            public EObject resolve(String handle) {
                for (EObject o : copy.getContents()) {
                    if (handle.equals(o.eGet(ID))) {
                        return o;
                    }
                }
                throw new IllegalArgumentException("no element " + handle);
            }

            @Override
            public void commit() {
                runCpr(copy.getContents().get(0));
            }

            @Override
            public Collection<Resource> resources() {
                return copy.getResourceSet().getResources();
            }

            @Override
            public Map<String, Boolean> evaluate(Collection<Resource> resources, Timing timing) {
                Prog.State s = read(resources.iterator().next().getContents().get(0));
                Map<String, Boolean> v = new LinkedHashMap<>();
                for (int k = 0; k < prog.constraints.size(); k++) {
                    long t = System.nanoTime();
                    v.put(names.get(k), prog.holds(k, s));
                    timing.invariant(names.get(k), System.nanoTime() - t);
                }
                return v;
            }

            @Override
            public void close() {
            }
        };
    }

    @Override
    public String handle(EObject element) {
        Object id = element.eGet(ID);
        if (id == null) {
            throw new IllegalArgumentException("no id");
        }
        return (String) id;
    }
}
