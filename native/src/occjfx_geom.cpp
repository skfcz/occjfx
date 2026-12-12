// occjfx geometry helpers: B-spline constructors from flat arrays and bounded faces.

#include "occjfx_geom.h"

#include <BRepBuilderAPI_MakeFace.hxx>
#include <BRepBuilderAPI_Sewing.hxx>
#include <BRepGProp.hxx>
#include <BRep_Builder.hxx>
#include <GProp_GProps.hxx>
#include <Geom_BSplineCurve.hxx>
#include <Geom_BSplineSurface.hxx>
#include <NCollection_HSequence.hxx>
#include <ShapeAnalysis_FreeBounds.hxx>
#include <ShapeFix_Face.hxx>
#include <TopExp_Explorer.hxx>
#include <Standard_ConstructionError.hxx>
#include <Standard_NullObject.hxx>
#include <NCollection_Array1.hxx>
#include <NCollection_Array2.hxx>
#include <TopoDS.hxx>
#include <TopoDS_Iterator.hxx>
#include <TopoDS_Face.hxx>
#include <TopoDS_Shape.hxx>
#include <TopoDS_Wire.hxx>

#include <cmath>
#include <vector>

namespace
{
//! Splits a flat knot vector into distinct knots and multiplicities.
void splitKnots(int32_t                            theNb,
                const double*                      theFlat,
                std::vector<double>&               theKnotsOut,
                std::vector<int>&                  theMults)
{
  if (theNb < 2 || theFlat == nullptr)
  {
    throw Standard_ConstructionError("occjfx: knot vector needs at least two values");
  }
  const double aRange = std::abs(theFlat[theNb - 1] - theFlat[0]);
  const double aTol   = std::max(1e-12, aRange * 1e-10);
  std::vector<double> aKnots;
  for (int32_t i = 0; i < theNb; ++i)
  {
    if (!aKnots.empty() && theFlat[i] < aKnots.back() - aTol)
    {
      throw Standard_ConstructionError("occjfx: knot vector is decreasing");
    }
    if (!aKnots.empty() && std::abs(theFlat[i] - aKnots.back()) <= aTol)
    {
      ++theMults.back();
    }
    else
    {
      aKnots.push_back(theFlat[i]);
      theMults.push_back(1);
    }
  }
  theKnotsOut = aKnots;
}

template <typename T>
NCollection_Array1<T> toArray(const std::vector<T>& theValues)
{
  NCollection_Array1<T> anArr(1, (int)theValues.size());
  for (size_t i = 0; i < theValues.size(); ++i)
  {
    anArr.SetValue((int)i + 1, theValues[i]);
  }
  return anArr;
}

//! The OCX / NURBS convention allows unclamped end knots with a multiplicity of degree + 1 or
//! less; OCCT accepts at most degree + 1 at the ends and degree inside.
void checkMults(const std::vector<int>& theMults, int32_t theDegree)
{
  for (size_t i = 1; i + 1 < theMults.size(); ++i)
  {
    if (theMults[i] > theDegree)
    {
      throw Standard_ConstructionError("occjfx: inner knot multiplicity exceeds the degree");
    }
  }
}
} // namespace

#define OCCJFX_GUARD_BEGIN                                                                         \
  try                                                                                              \
  {
#define OCCJFX_GUARD_END(theRet)                                                                   \
  }                                                                                                \
  catch (...)                                                                                      \
  {                                                                                                \
    occjfx::handle_exception();                                                                    \
  }                                                                                                \
  return theRet;

extern "C" {

OCCJFX_API occ_Geom_Curve* occjfx_geom_bspline_curve(int32_t       theNbPoles,
                                                     const double* thePoles,
                                                     const double* theWeights,
                                                     int32_t       theNbKnots,
                                                     const double* theKnots,
                                                     int32_t       theDegree)
{
  OCCJFX_GUARD_BEGIN
  if (thePoles == nullptr || theNbPoles < 2)
  {
    throw Standard_ConstructionError("occjfx_geom_bspline_curve: at least two poles needed");
  }
  if (theNbKnots != theNbPoles + theDegree + 1)
  {
    throw Standard_ConstructionError("occjfx_geom_bspline_curve: expected #poles + degree + 1 knots");
  }
  NCollection_Array1<gp_Pnt> aPoles(1, theNbPoles);
  for (int32_t i = 0; i < theNbPoles; ++i)
  {
    aPoles.SetValue(i + 1, gp_Pnt(thePoles[3 * i], thePoles[3 * i + 1], thePoles[3 * i + 2]));
  }
  std::vector<double>                aKnots;
  std::vector<int>                   aMults;
  splitKnots(theNbKnots, theKnots, aKnots, aMults);
  checkMults(aMults, theDegree);
  const NCollection_Array1<int> aMultArr = toArray(aMults);

  occ::handle<Geom_BSplineCurve> aCurve;
  if (theWeights != nullptr)
  {
    NCollection_Array1<double> aWeights(1, theNbPoles);
    for (int32_t i = 0; i < theNbPoles; ++i)
    {
      aWeights.SetValue(i + 1, theWeights[i]);
    }
    aCurve = new Geom_BSplineCurve(aPoles, aWeights, toArray(aKnots), aMultArr, theDegree, false);
  }
  else
  {
    aCurve = new Geom_BSplineCurve(aPoles, toArray(aKnots), aMultArr, theDegree, false);
  }
  Geom_Curve* aResult = aCurve.get();
  aResult->IncrementRefCounter();
  return reinterpret_cast<occ_Geom_Curve*>(aResult);
  OCCJFX_GUARD_END(nullptr)
}

OCCJFX_API occ_Geom_Surface* occjfx_geom_bspline_surface(int32_t       theNbUPoles,
                                                         int32_t       theNbVPoles,
                                                         const double* thePoles,
                                                         const double* theWeights,
                                                         int32_t       theNbUKnots,
                                                         const double* theUKnots,
                                                         int32_t       theNbVKnots,
                                                         const double* theVKnots,
                                                         int32_t       theUDegree,
                                                         int32_t       theVDegree)
{
  OCCJFX_GUARD_BEGIN
  if (thePoles == nullptr || theNbUPoles < 2 || theNbVPoles < 2)
  {
    throw Standard_ConstructionError("occjfx_geom_bspline_surface: at least 2 x 2 poles needed");
  }
  if (theNbUKnots != theNbUPoles + theUDegree + 1 || theNbVKnots != theNbVPoles + theVDegree + 1)
  {
    throw Standard_ConstructionError("occjfx_geom_bspline_surface: expected #poles + degree + 1 knots");
  }
  NCollection_Array2<gp_Pnt> aPoles(1, theNbUPoles, 1, theNbVPoles);
  for (int32_t i = 0; i < theNbUPoles; ++i)
  {
    for (int32_t j = 0; j < theNbVPoles; ++j)
    {
      const double* aP = thePoles + ((size_t)i * theNbVPoles + j) * 3;
      aPoles.SetValue(i + 1, j + 1, gp_Pnt(aP[0], aP[1], aP[2]));
    }
  }
  std::vector<double>                aUKnots, aVKnots;
  std::vector<int>                   aUMults, aVMults;
  splitKnots(theNbUKnots, theUKnots, aUKnots, aUMults);
  splitKnots(theNbVKnots, theVKnots, aVKnots, aVMults);
  checkMults(aUMults, theUDegree);
  checkMults(aVMults, theVDegree);
  const NCollection_Array1<int> aUMultArr = toArray(aUMults);
  const NCollection_Array1<int> aVMultArr = toArray(aVMults);

  occ::handle<Geom_BSplineSurface> aSurface;
  if (theWeights != nullptr)
  {
    NCollection_Array2<double> aWeights(1, theNbUPoles, 1, theNbVPoles);
    for (int32_t i = 0; i < theNbUPoles; ++i)
    {
      for (int32_t j = 0; j < theNbVPoles; ++j)
      {
        aWeights.SetValue(i + 1, j + 1, theWeights[(size_t)i * theNbVPoles + j]);
      }
    }
    aSurface = new Geom_BSplineSurface(aPoles, aWeights, toArray(aUKnots), toArray(aVKnots), aUMultArr,
                                       aVMultArr, theUDegree, theVDegree, false, false);
  }
  else
  {
    aSurface = new Geom_BSplineSurface(aPoles, toArray(aUKnots), toArray(aVKnots), aUMultArr, aVMultArr,
                                       theUDegree, theVDegree, false, false);
  }
  Geom_Surface* aResult = aSurface.get();
  aResult->IncrementRefCounter();
  return reinterpret_cast<occ_Geom_Surface*>(aResult);
  OCCJFX_GUARD_END(nullptr)
}

OCCJFX_API occ_TopoDS_Shape* occjfx_geom_bounded_face(const occ_Geom_Surface* theSurface,
                                                      const occ_TopoDS_Wire*  theWire,
                                                      double                  theTolerance)
{
  OCCJFX_GUARD_BEGIN
  if (theSurface == nullptr)
  {
    throw Standard_NullObject("occjfx_geom_bounded_face: null surface");
  }
  occ::handle<Geom_Surface> aSurface(const_cast<Geom_Surface*>(reinterpret_cast<const Geom_Surface*>(theSurface)));
  const double aTol = theTolerance > 0.0 ? theTolerance : 1.0e-6;
  if (theWire == nullptr)
  {
    BRepBuilderAPI_MakeFace aMaker(aSurface, aTol);
    if (!aMaker.IsDone())
    {
      throw Standard_ConstructionError("occjfx_geom_bounded_face: cannot create the face");
    }
    return reinterpret_cast<occ_TopoDS_Shape*>(new TopoDS_Shape(aMaker.Face()));
  }
  const TopoDS_Wire& aWire = *reinterpret_cast<const TopoDS_Wire*>(theWire);
  if (aWire.IsNull())
  {
    throw Standard_NullObject("occjfx_geom_bounded_face: null wire");
  }
  // the wire has 3D curves only: the face builder adds it as is, ShapeFix computes the
  // missing 2D curves (projection on the surface), fixes the orientation of the wire and
  // adds natural bounds where needed
  BRepBuilderAPI_MakeFace aMaker(aSurface, aWire, true);
  if (!aMaker.IsDone())
  {
    throw Standard_ConstructionError("occjfx_geom_bounded_face: cannot create the face");
  }
  ShapeFix_Face aFix(aMaker.Face());
  aFix.SetPrecision(aTol);
  aFix.SetMaxTolerance(std::max(aTol * 100.0, 1.0e-3));
  aFix.FixOrientationMode() = 0; // done below, independent of the parametrization
  aFix.FixMissingSeamMode() = 1;
  aFix.Perform();
  TopoDS_Face aFace = aFix.Face();
  // the boundary must run counter clockwise in the parameter space (material on the left): a
  // clockwise boundary gives a "hole" in an infinite face, i.e. a negative area. Then the
  // repaired wires (which have their 2D curves now) are reversed.
  GProp_GProps aProps;
  BRepGProp::SurfaceProperties(aFace, aProps);
  if (aProps.Mass() < 0.0)
  {
    TopoDS_Face  aReversed = TopoDS::Face(aFace.EmptyCopied());
    BRep_Builder aBuilder;
    for (TopoDS_Iterator anIt(aFace, false, false); anIt.More(); anIt.Next())
    {
      aBuilder.Add(aReversed, anIt.Value().Reversed());
    }
    aFace = aReversed;
  }
  return reinterpret_cast<occ_TopoDS_Shape*>(new TopoDS_Shape(aFace));
  OCCJFX_GUARD_END(nullptr)
}

OCCJFX_API occ_TopoDS_Shape* occjfx_geom_connect_edges(const occ_TopoDS_Shape* const* theEdges,
                                                       int32_t                       theNbEdges,
                                                       double                        theTolerance)
{
  OCCJFX_GUARD_BEGIN
  occ::handle<NCollection_HSequence<TopoDS_Shape>> anEdges = new NCollection_HSequence<TopoDS_Shape>();
  for (int32_t i = 0; i < theNbEdges; ++i)
  {
    const TopoDS_Shape* anEdge = reinterpret_cast<const TopoDS_Shape*>(theEdges[i]);
    if (anEdge != nullptr && !anEdge->IsNull() && anEdge->ShapeType() == TopAbs_EDGE)
    {
      anEdges->Append(*anEdge);
    }
  }
  if (anEdges->IsEmpty())
  {
    throw Standard_ConstructionError("occjfx_geom_connect_edges: no edges");
  }
  occ::handle<NCollection_HSequence<TopoDS_Shape>> aWires =
    ShapeAnalysis_FreeBounds::ConnectEdgesToWires(anEdges, theTolerance > 0.0 ? theTolerance : 1.0e-6, false);
  TopoDS_Shape aBest;
  int          aBestNb = 0;
  for (int i = 1; aWires.get() != nullptr && i <= aWires->Length(); ++i)
  {
    int aNb = 0;
    for (TopExp_Explorer anExp(aWires->Value(i), TopAbs_EDGE); anExp.More(); anExp.Next())
    {
      ++aNb;
    }
    if (aNb > aBestNb)
    {
      aBestNb = aNb;
      aBest   = aWires->Value(i);
    }
  }
  if (aBest.IsNull())
  {
    throw Standard_ConstructionError("occjfx_geom_connect_edges: edges do not form a wire");
  }
  return reinterpret_cast<occ_TopoDS_Shape*>(new TopoDS_Shape(aBest));
  OCCJFX_GUARD_END(nullptr)
}

OCCJFX_API occ_TopoDS_Shape* occjfx_geom_sew(const occ_TopoDS_Shape* const* theShapes,
                                             int32_t                       theNbShapes,
                                             double                        theTolerance)
{
  OCCJFX_GUARD_BEGIN
  BRepBuilderAPI_Sewing aSewing(theTolerance > 0.0 ? theTolerance : 1.0e-6);
  int32_t               aNb = 0;
  for (int32_t i = 0; i < theNbShapes; ++i)
  {
    const TopoDS_Shape* aShape = reinterpret_cast<const TopoDS_Shape*>(theShapes[i]);
    if (aShape != nullptr && !aShape->IsNull())
    {
      aSewing.Add(*aShape);
      ++aNb;
    }
  }
  if (aNb == 0)
  {
    throw Standard_ConstructionError("occjfx_geom_sew: no shapes");
  }
  aSewing.Perform();
  TopoDS_Shape aResult = aSewing.SewedShape();
  if (aResult.IsNull())
  {
    throw Standard_ConstructionError("occjfx_geom_sew: sewing failed");
  }
  return reinterpret_cast<occ_TopoDS_Shape*>(new TopoDS_Shape(aResult));
  OCCJFX_GUARD_END(nullptr)
}

} // extern "C"
