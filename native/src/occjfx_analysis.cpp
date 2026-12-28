// occjfx geometry analysis: intersections and minimal distances of edges and faces.

#include "occjfx_analysis.h"

#include <BRepAdaptor_Curve.hxx>
#include <BRepAlgoAPI_Common.hxx>
#include <BRepBuilderAPI_MakeEdge.hxx>
#include <BRepBuilderAPI_MakeVertex.hxx>
#include <BRepTools.hxx>
#include <BRepExtrema_DistShapeShape.hxx>
#include <BRep_Builder.hxx>
#include <BRep_Tool.hxx>
#include <GeomAbs_Shape.hxx>
#include <GeomAPI_ExtremaCurveCurve.hxx>
#include <Geom_Curve.hxx>
#include <Geom_Surface.hxx>
#include <Precision.hxx>
#include <IntTools_CommonPrt.hxx>
#include <IntTools_Context.hxx>
#include <IntTools_EdgeEdge.hxx>
#include <IntTools_EdgeFace.hxx>
#include <IntTools_Range.hxx>
#include <ShapeAnalysis_Surface.hxx>
#include <Standard_ConstructionError.hxx>
#include <Standard_NullObject.hxx>
#include <Standard_TypeMismatch.hxx>
#include <NCollection_Array1.hxx>
#include <NCollection_IndexedDataMap.hxx>
#include <NCollection_IndexedMap.hxx>
#include <NCollection_List.hxx>
#include <TopExp.hxx>
#include <TopExp_Explorer.hxx>
#include <TopoDS.hxx>
#include <TopoDS_Edge.hxx>
#include <TopoDS_Compound.hxx>
#include <TopoDS_Face.hxx>
#include <TopTools_ShapeMapHasher.hxx>
#include <TopoDS_Shape.hxx>
#include <TopoDS_Vertex.hxx>
#include <gp_Pnt.hxx>
#include <gp_Lin.hxx>
#include <gp_Pnt2d.hxx>

#include <algorithm>
#include <cmath>
#include <cstdlib>
#include <cstring>
#include <new>
#include <vector>

namespace
{
const TopoDS_Shape& shapeOf(const occ_TopoDS_Shape* theShape, TopAbs_ShapeEnum theType)
{
  const TopoDS_Shape* aShape = reinterpret_cast<const TopoDS_Shape*>(theShape);
  if (aShape == nullptr || aShape->IsNull())
  {
    throw Standard_NullObject("occjfx_analysis: null shape");
  }
  if (aShape->ShapeType() != theType)
  {
    throw Standard_TypeMismatch("occjfx_analysis: unexpected shape type");
  }
  return *aShape;
}

TopoDS_Edge edgeOf(const occ_TopoDS_Shape* theShape)
{
  const TopoDS_Edge anEdge = TopoDS::Edge(shapeOf(theShape, TopAbs_EDGE));
  if (BRep_Tool::Degenerated(anEdge))
  {
    throw Standard_ConstructionError("occjfx_analysis: degenerated edge");
  }
  double aFirst = 0.0, aLast = 0.0;
  BRep_Tool::Range(anEdge, aFirst, aLast);
  if (Precision::IsInfinite(aFirst) || Precision::IsInfinite(aLast))
  {
    throw Standard_ConstructionError("occjfx_analysis: unbounded curve, trim it first");
  }
  return anEdge;
}

TopoDS_Face faceOf(const occ_TopoDS_Shape* theShape)
{
  const TopoDS_Face aFace = TopoDS::Face(shapeOf(theShape, TopAbs_FACE));
  double            aUMin = 0.0, aUMax = 0.0, aVMin = 0.0, aVMax = 0.0;
  BRepTools::UVBounds(aFace, aUMin, aUMax, aVMin, aVMax);
  if (Precision::IsInfinite(aUMin) || Precision::IsInfinite(aUMax) || Precision::IsInfinite(aVMin)
      || Precision::IsInfinite(aVMax))
  {
    throw Standard_ConstructionError("occjfx_analysis: unbounded surface, trim it first");
  }
  return aFace;
}

gp_Pnt pointAt(const TopoDS_Edge& theEdge, double theT)
{
  double                        aFirst = 0.0, aLast = 0.0;
  const occ::handle<Geom_Curve> aCurve = BRep_Tool::Curve(theEdge, aFirst, aLast);
  if (aCurve.IsNull())
  {
    throw Standard_ConstructionError("occjfx_analysis: edge without 3D curve");
  }
  return aCurve->Value(theT);
}

void append(std::vector<double>& theValues, const gp_Pnt& thePnt)
{
  theValues.push_back(thePnt.X());
  theValues.push_back(thePnt.Y());
  theValues.push_back(thePnt.Z());
}

int32_t publish(const std::vector<double>& theValues, int theSize, double** theRecords)
{
  if (!theValues.empty())
  {
    *theRecords = static_cast<double*>(std::malloc(theValues.size() * sizeof(double)));
    if (*theRecords == nullptr)
    {
      throw std::bad_alloc();
    }
    std::memcpy(*theRecords, theValues.data(), theValues.size() * sizeof(double));
  }
  return static_cast<int32_t>(theValues.size() / theSize);
}

//! Parameter on theEdge of a solution of BRepExtrema_DistShapeShape.
double edgeParameter(const BRepExtrema_DistShapeShape& theDist,
                     bool                              theFirst,
                     int                               theIndex,
                     const TopoDS_Edge&                theEdge)
{
  const BRepExtrema_SupportType aType =
    theFirst ? theDist.SupportTypeShape1(theIndex) : theDist.SupportTypeShape2(theIndex);
  if (aType == BRepExtrema_IsVertex)
  {
    const TopoDS_Shape aVertex =
      theFirst ? theDist.SupportOnShape1(theIndex) : theDist.SupportOnShape2(theIndex);
    return BRep_Tool::Parameter(TopoDS::Vertex(aVertex), theEdge);
  }
  double aT = 0.0;
  if (theFirst)
  {
    theDist.ParOnEdgeS1(theIndex, aT);
  }
  else
  {
    theDist.ParOnEdgeS2(theIndex, aT);
  }
  return aT;
}

//! An intersection of two edges before it is written out.
struct CurveHit
{
  bool   isSegment;
  double t1, t1End, t2, t2End;
};

bool isNear(const gp_Pnt& thePnt, const TopoDS_Shape& theShape, double theTolerance)
{
  const BRepExtrema_DistShapeShape aDist(BRepBuilderAPI_MakeVertex(thePnt).Vertex(), theShape);
  return aDist.IsDone() && aDist.Value() <= theTolerance;
}

//! Parameter half way between two parameters, across the seam of a closed curve if shorter.
double middle(const TopoDS_Edge& theEdge, double theA, double theB)
{
  double aFirst = 0.0, aLast = 0.0;
  BRep_Tool::Range(theEdge, aFirst, aLast);
  const double aRange = aLast - aFirst;
  double       aMid   = 0.5 * (theA + theB);
  if (std::abs(theB - theA) > 0.5 * aRange
      && pointAt(theEdge, aFirst).Distance(pointAt(theEdge, aLast)) <= Precision::Confusion())
  {
    aMid += aMid - aFirst < 0.5 * aRange ? 0.5 * aRange : -0.5 * aRange;
  }
  return aMid;
}

//! IntTools_EdgeEdge reports the ends of a common segment only roughly, possibly beyond the end
//! of the other edge: moves an end of the range on the first edge inwards (bisection) until it is
//! within the tolerance of the second edge. theInside is a parameter within the segment.
double trimEnd(const TopoDS_Edge& theEdge1,
               const TopoDS_Edge& theEdge2,
               double             theEnd,
               double             theInside,
               double             theTolerance)
{
  if (isNear(pointAt(theEdge1, theEnd), theEdge2, theTolerance))
  {
    return theEnd;
  }
  double anOut = theEnd, anIn = theInside;
  for (int i = 0; i < 60 && std::abs(anIn - anOut) > Precision::PConfusion(); ++i)
  {
    const double aMid = 0.5 * (anIn + anOut);
    (isNear(pointAt(theEdge1, aMid), theEdge2, theTolerance) ? anIn : anOut) = aMid;
  }
  return anIn;
}

//! Parameter on theEdge of the point closest to thePnt.
double closestParameter(const gp_Pnt& thePnt, const TopoDS_Edge& theEdge)
{
  const BRepExtrema_DistShapeShape aDist(BRepBuilderAPI_MakeVertex(thePnt).Vertex(), theEdge);
  if (!aDist.IsDone() || aDist.NbSolution() < 1)
  {
    throw Standard_ConstructionError("occjfx_analysis: point projection failed");
  }
  return edgeParameter(aDist, false, 1, theEdge);
}

//! Adds a point unless it belongs to a known contact: within a known segment, or connected to
//! a known point by a stretch on which the curves do not separate.
void addPoint(std::vector<CurveHit>& theHits,
              const TopoDS_Edge&     theEdge1,
              const TopoDS_Edge&     theEdge2,
              double                 theT1,
              double                 theT2,
              double                 theTolerance)
{
  const gp_Pnt aPnt = pointAt(theEdge1, theT1);
  for (const CurveHit& aHit : theHits)
  {
    if (aHit.isSegment)
    {
      const double aPTol = 1.0e-7;
      if (theT1 >= std::min(aHit.t1, aHit.t1End) - aPTol
          && theT1 <= std::max(aHit.t1, aHit.t1End) + aPTol)
      {
        return;
      }
    }
    else if (aPnt.Distance(pointAt(theEdge1, aHit.t1)) <= theTolerance
               ? isNear(pointAt(theEdge1, middle(theEdge1, theT1, aHit.t1)), theEdge2, theTolerance)
                   && isNear(pointAt(theEdge2, middle(theEdge2, theT2, aHit.t2)), theEdge1, theTolerance)
               : isNear(pointAt(theEdge1, middle(theEdge1, theT1, aHit.t1)), theEdge2, 0.01 * theTolerance)
                   && isNear(pointAt(theEdge2, middle(theEdge2, theT2, aHit.t2)), theEdge1, 0.01 * theTolerance))
    {
      return;
    }
  }
  theHits.push_back({false, theT1, theT1, theT2, theT2});
}

//! Intersection of two straight edges. IntTools_EdgeEdge drops the common point of lines
//! sharing a vertex and gives wrong ranges for overlapping lines of opposite direction.
void intersectLines(const BRepAdaptor_Curve& theCurve1,
                    const BRepAdaptor_Curve& theCurve2,
                    double                   theTolerance,
                    std::vector<CurveHit>&   theHits)
{
  const gp_Lin aLine1 = theCurve1.Line();
  const gp_Lin aLine2 = theCurve2.Line();
  const gp_XYZ aP1 = aLine1.Location().XYZ(), aP2 = aLine2.Location().XYZ();
  const gp_XYZ aD1 = aLine1.Direction().XYZ(), aD2 = aLine2.Direction().XYZ();
  const double aA1 = theCurve1.FirstParameter(), aB1 = theCurve1.LastParameter();
  const double aA2 = theCurve2.FirstParameter(), aB2 = theCurve2.LastParameter();
  const double aCos = aD1.Dot(aD2);

  const gp_Pnt aStart2 = theCurve2.Value(aA2), anEnd2 = theCurve2.Value(aB2);
  if (aLine1.Distance(aStart2) <= theTolerance && aLine1.Distance(anEnd2) <= theTolerance)
  {
    // collinear: overlap of the parameter ranges, measured on the first line
    const double aS2 = (aStart2.XYZ() - aP1).Dot(aD1);
    const double aE2 = (anEnd2.XYZ() - aP1).Dot(aD1);
    const double aLow  = std::max(aA1, std::min(aS2, aE2));
    const double aHigh = std::min(aB1, std::max(aS2, aE2));
    if (aHigh < aLow - theTolerance)
    {
      return;
    }
    const auto onSecond = [&](double theS) {
      return std::max(aA2, std::min(aB2, (aP1 + aD1 * theS - aP2).Dot(aD2)));
    };
    if (aHigh - aLow > theTolerance)
    {
      theHits.push_back({true, aLow, aHigh, onSecond(aLow), onSecond(aHigh)});
    }
    else
    {
      const double aS = std::max(aA1, std::min(aB1, 0.5 * (aLow + aHigh)));
      theHits.push_back({false, aS, aS, onSecond(aS), onSecond(aS)});
    }
    return;
  }

  // closest points of the two segments
  const gp_XYZ aW     = aP1 - aP2;
  const double aDenom = aD1.Crossed(aD2).SquareModulus();
  double       aS     = aDenom > 1.0e-24 ? (aCos * aD2.Dot(aW) - aD1.Dot(aW)) / aDenom : aA1;
  aS                  = std::max(aA1, std::min(aB1, aS));
  const double aT     = std::max(aA2, std::min(aB2, (aP1 + aD1 * aS - aP2).Dot(aD2)));
  aS                  = std::max(aA1, std::min(aB1, (aP2 + aD2 * aT - aP1).Dot(aD1)));
  if ((aP1 + aD1 * aS - aP2 - aD2 * aT).Modulus() <= theTolerance)
  {
    theHits.push_back({false, aS, aS, aT, aT});
  }
}

using ShapeMap = NCollection_IndexedMap<TopoDS_Shape, TopTools_ShapeMapHasher>;

//! Projects points onto the faces of a shape, or onto its edges if it has no faces.
class Projector
{
public:
  struct Hit
  {
    double       distance = 0.0;
    gp_Pnt       point;
    double       a = 0.0, b = 0.0;
    bool         onBoundary = false;
    TopoDS_Shape support;
  };

  explicit Projector(const occ_TopoDS_Shape* theTarget)
  {
    const TopoDS_Shape* aTarget = reinterpret_cast<const TopoDS_Shape*>(theTarget);
    if (aTarget == nullptr || aTarget->IsNull())
    {
      throw Standard_NullObject("occjfx_analysis: null shape");
    }
    if (TopExp_Explorer(*aTarget, TopAbs_SOLID).More())
    {
      throw Standard_TypeMismatch("occjfx_analysis: solids are not supported, pass their faces");
    }
    myHasFaces = TopExp_Explorer(*aTarget, TopAbs_FACE).More();
    TopExp::MapShapes(*aTarget, myHasFaces ? TopAbs_FACE : TopAbs_EDGE, myItems);

    BRep_Builder    aBuilder;
    TopoDS_Compound anItems, aBorder;
    aBuilder.MakeCompound(anItems);
    aBuilder.MakeCompound(aBorder);
    // how often each edge is used by faces, or each vertex by edges
    NCollection_IndexedDataMap<TopoDS_Shape, int, TopTools_ShapeMapHasher> aUses;
    const auto use = [&aUses](const TopoDS_Shape& theShape) {
      if (!aUses.Contains(theShape))
      {
        aUses.Add(theShape, 0);
      }
      ++aUses.ChangeFromKey(theShape);
    };
    for (int i = 1; i <= myItems.Extent(); ++i)
    {
      const TopoDS_Shape&  anItem = myItems(i);
      const occ_TopoDS_Shape* aRef = reinterpret_cast<const occ_TopoDS_Shape*>(&anItem);
      if (myHasFaces)
      {
        faceOf(aRef); // rejects unbounded surfaces
        for (TopExp_Explorer anExp(anItem, TopAbs_EDGE); anExp.More(); anExp.Next())
        {
          if (!BRep_Tool::Degenerated(TopoDS::Edge(anExp.Current())))
          {
            use(anExp.Current());
          }
        }
      }
      else
      {
        if (BRep_Tool::Degenerated(TopoDS::Edge(anItem)))
        {
          continue;
        }
        edgeOf(aRef); // rejects unbounded curves
        TopoDS_Vertex aFirst, aLast;
        TopExp::Vertices(TopoDS::Edge(anItem), aFirst, aLast);
        for (const TopoDS_Vertex& aVertex : {aFirst, aLast})
        {
          if (!aVertex.IsNull())
          {
            use(aVertex);
          }
        }
      }
      aBuilder.Add(anItems, anItem);
    }
    for (int i = 1; i <= aUses.Extent(); ++i)
    {
      if (aUses(i) == 1)
      {
        aBuilder.Add(aBorder, aUses.FindKey(i));
        myHasBorder = true;
      }
    }
    myBorder = aBorder;
    myDist.LoadS2(anItems);
  }

  Hit project(const gp_Pnt& thePnt)
  {
    myDist.LoadS1(BRepBuilderAPI_MakeVertex(thePnt).Vertex());
    if (!myDist.Perform() || myDist.NbSolution() < 1)
    {
      throw Standard_ConstructionError("occjfx_analysis: point projection failed");
    }
    Hit aHit;
    aHit.distance = myDist.Value();
    aHit.point    = myDist.PointOnShape2(1);

    const BRepExtrema_SupportType aType    = myDist.SupportTypeShape2(1);
    const TopoDS_Shape            aSupport = myDist.SupportOnShape2(1);
    const TopAbs_ShapeEnum        anItemType = myHasFaces ? TopAbs_FACE : TopAbs_EDGE;
    if (aSupport.ShapeType() == anItemType)
    {
      aHit.support = aSupport;
    }
    else
    {
      // the face or edge which has the supporting edge or vertex
      for (int i = 1; i <= myItems.Extent() && aHit.support.IsNull(); ++i)
      {
        for (TopExp_Explorer anExp(myItems(i), aSupport.ShapeType()); anExp.More(); anExp.Next())
        {
          if (anExp.Current().IsSame(aSupport))
          {
            aHit.support = myItems(i);
            break;
          }
        }
      }
    }
    if (aHit.support.IsNull())
    {
      throw Standard_ConstructionError("occjfx_analysis: point projection failed");
    }

    if (!myHasFaces)
    {
      aHit.a = edgeParameter(myDist, false, 1, TopoDS::Edge(aHit.support));
    }
    else if (aType == BRepExtrema_IsInFace)
    {
      myDist.ParOnFaceS2(1, aHit.a, aHit.b);
    }
    else
    {
      ShapeAnalysis_Surface aSurface(BRep_Tool::Surface(TopoDS::Face(aHit.support)));
      const gp_Pnt2d        aUV = aSurface.ValueOfUV(aHit.point, Precision::Confusion());
      aHit.a                    = aUV.X();
      aHit.b                    = aUV.Y();
    }
    if (myHasBorder && (!myHasFaces || aType != BRepExtrema_IsInFace))
    {
      aHit.onBoundary = isNear(aHit.point, myBorder, 2.0 * Precision::Confusion());
    }
    return aHit;
  }

private:
  bool                       myHasFaces  = false;
  bool                       myHasBorder = false;
  ShapeMap                   myItems;
  TopoDS_Shape               myBorder;
  BRepExtrema_DistShapeShape myDist;
};

occ_TopoDS_Shape* newShape(const TopoDS_Shape& theShape)
{
  return reinterpret_cast<occ_TopoDS_Shape*>(new TopoDS_Shape(theShape));
}
} // namespace

extern "C" {

OCCJFX_API int32_t occjfx_analysis_intersect_curves(const occ_TopoDS_Shape* theEdge1,
                                                    const occ_TopoDS_Shape* theEdge2,
                                                    double                  theTolerance,
                                                    double**                theRecords)
{
  try
  {
    *theRecords               = nullptr;
    const TopoDS_Edge anEdge1 = edgeOf(theEdge1);
    const TopoDS_Edge anEdge2 = edgeOf(theEdge2);
    const double      aTol =
      std::max(0.0, theTolerance) + BRep_Tool::Tolerance(anEdge1) + BRep_Tool::Tolerance(anEdge2);

    std::vector<CurveHit>   aHits;
    const BRepAdaptor_Curve aCurve1(anEdge1), aCurve2(anEdge2);
    if (aCurve1.GetType() == GeomAbs_Line && aCurve2.GetType() == GeomAbs_Line)
    {
      intersectLines(aCurve1, aCurve2, aTol, aHits);
    }
    else
    {
      IntTools_EdgeEdge anInter(anEdge1, anEdge2);
      anInter.SetFuzzyValue(theTolerance);
      anInter.Perform();
      if (!anInter.IsDone())
      {
        throw Standard_ConstructionError("occjfx_analysis: curve intersection failed");
      }
      const NCollection_Sequence<IntTools_CommonPrt>& aParts = anInter.CommonParts();
      // segments first, so that points on them are recognized
      for (int i = 1; i <= aParts.Length(); ++i)
      {
        const IntTools_CommonPrt& aPart = aParts.Value(i);
        if (aPart.Type() == TopAbs_EDGE)
        {
          CurveHit aHit{true, 0.0, 0.0, 0.0, 0.0};
          aPart.Range1(aHit.t1, aHit.t1End);
          aPart.Ranges2().First().Range(aHit.t2, aHit.t2End);
          const double aMid    = 0.5 * (aHit.t1 + aHit.t1End);
          const double aStartT = trimEnd(anEdge1, anEdge2, aHit.t1, aMid, aTol);
          const double anEndT  = trimEnd(anEdge1, anEdge2, aHit.t1End, aMid, aTol);
          if (aStartT != aHit.t1)
          {
            aHit.t2 = closestParameter(pointAt(anEdge1, aStartT), anEdge2);
          }
          if (anEndT != aHit.t1End)
          {
            aHit.t2End = closestParameter(pointAt(anEdge1, anEndT), anEdge2);
          }
          aHit.t1    = aStartT;
          aHit.t1End = anEndT;
          // ranges are increasing on both edges: order t2 like the end points
          const gp_Pnt aStart = pointAt(anEdge1, aHit.t1);
          if (aStart.SquareDistance(pointAt(anEdge2, aHit.t2End))
              < aStart.SquareDistance(pointAt(anEdge2, aHit.t2)))
          {
            std::swap(aHit.t2, aHit.t2End);
          }
          aHits.push_back(aHit);
        }
      }
      for (int i = 1; i <= aParts.Length(); ++i)
      {
        const IntTools_CommonPrt& aPart = aParts.Value(i);
        if (aPart.Type() != TopAbs_EDGE)
        {
          addPoint(aHits, anEdge1, anEdge2, aPart.VertexParameter1(), aPart.VertexParameter2(), aTol);
        }
      }
      // contacts which IntTools misses, e.g. tangencies on the seam of a circle
      const BRepExtrema_DistShapeShape aDist(anEdge1, anEdge2);
      for (int i = 1; aDist.IsDone() && i <= aDist.NbSolution(); ++i)
      {
        if (aDist.Value() <= aTol)
        {
          addPoint(aHits, anEdge1, anEdge2, edgeParameter(aDist, true, i, anEdge1),
                   edgeParameter(aDist, false, i, anEdge2), aTol);
        }
      }
      // Between two free-form curves the search below can run practically for ever, e.g. for splines
      // which continue each other smoothly; the contacts at the least distance are known already.
      const auto isFreeForm = [](const BRepAdaptor_Curve& theCurve) {
        return theCurve.GetType() == GeomAbs_BSplineCurve || theCurve.GetType() == GeomAbs_BezierCurve
               || theCurve.GetType() == GeomAbs_OtherCurve;
      };
      if (!isFreeForm(aCurve1) || !isFreeForm(aCurve2))
      {
        double                        aFirst1 = 0.0, aLast1 = 0.0, aFirst2 = 0.0, aLast2 = 0.0;
        const occ::handle<Geom_Curve> aGeom1 = BRep_Tool::Curve(anEdge1, aFirst1, aLast1);
        const occ::handle<Geom_Curve> aGeom2 = BRep_Tool::Curve(anEdge2, aFirst2, aLast2);
        GeomAPI_ExtremaCurveCurve anExtrema(aGeom1, aGeom2, aFirst1, aLast1, aFirst2, aLast2);
        // parallel or coinciding curves have no isolated extrema, asking for them crashes
        const int aNbExtrema =
          anExtrema.Extrema().IsDone() && !anExtrema.Extrema().IsParallel() ? anExtrema.NbExtrema() : 0;
        for (int i = 1; i <= aNbExtrema; ++i)
        {
          if (anExtrema.Distance(i) <= aTol)
          {
            double aT1 = 0.0, aT2 = 0.0;
            anExtrema.Parameters(i, aT1, aT2);
            addPoint(aHits, anEdge1, anEdge2, aT1, aT2, aTol);
          }
        }
      }
    }
    std::sort(aHits.begin(), aHits.end(),
              [](const CurveHit& theA, const CurveHit& theB) { return theA.t1 < theB.t1; });

    std::vector<double> aValues;
    for (const CurveHit& aHit : aHits)
    {
      aValues.push_back(aHit.isSegment ? 1.0 : 0.0);
      append(aValues, pointAt(anEdge1, aHit.t1));
      append(aValues, pointAt(anEdge1, aHit.t1End));
      aValues.insert(aValues.end(), {aHit.t1, aHit.t1End, aHit.t2, aHit.t2End});
    }
    return publish(aValues, OCCJFX_CURVE_CURVE_SIZE, theRecords);
  }
  catch (...)
  {
    occjfx::handle_exception();
  }
  return -1;
}

OCCJFX_API int32_t occjfx_analysis_intersect_curve_surface(const occ_TopoDS_Shape* theEdge,
                                                           const occ_TopoDS_Shape* theFace,
                                                           double                  theTolerance,
                                                           double**                theRecords)
{
  try
  {
    *theRecords              = nullptr;
    const TopoDS_Edge anEdge = edgeOf(theEdge);
    const TopoDS_Face aFace  = faceOf(theFace);
    const double      aTol =
      std::max(0.0, theTolerance) + BRep_Tool::Tolerance(anEdge) + BRep_Tool::Tolerance(aFace);

    double                        aFirst = 0.0, aLast = 0.0;
    const occ::handle<Geom_Curve> aCurve = BRep_Tool::Curve(anEdge, aFirst, aLast);
    IntTools_EdgeFace             anInter;
    anInter.SetEdge(anEdge);
    anInter.SetFace(aFace);
    anInter.SetRange(aFirst, aLast);
    anInter.SetFuzzyValue(theTolerance);
    anInter.SetContext(new IntTools_Context());
    anInter.Perform();
    if (!anInter.IsDone())
    {
      throw Standard_ConstructionError("occjfx_analysis: curve / surface intersection failed");
    }

    std::vector<std::pair<double, double>> aSegments; // parameter ranges on the edge
    std::vector<double>                    aPoints;
    const auto addContact = [&](double theT) {
      const gp_Pnt aPnt = pointAt(anEdge, theT);
      for (const auto& aSegment : aSegments)
      {
        if (theT >= aSegment.first - 1.0e-7 && theT <= aSegment.second + 1.0e-7)
        {
          return;
        }
      }
      for (double aKnown : aPoints)
      {
        const double aMidTol = aPnt.Distance(pointAt(anEdge, aKnown)) <= aTol ? aTol : 0.01 * aTol;
        if (isNear(pointAt(anEdge, middle(anEdge, theT, aKnown)), aFace, aMidTol))
        {
          return;
        }
      }
      aPoints.push_back(theT);
    };

    const NCollection_Sequence<IntTools_CommonPrt>& aParts = anInter.CommonParts();
    for (int i = 1; i <= aParts.Length(); ++i)
    {
      const IntTools_CommonPrt& aPart = aParts.Value(i);
      if (aPart.Type() != TopAbs_EDGE)
      {
        continue;
      }
      // the curve lies in the surface, the reported range ignores the bounds of the face
      double aT = 0.0, aTEnd = 0.0;
      aPart.Range1(aT, aTEnd);
      const TopoDS_Edge  aPiece = BRepBuilderAPI_MakeEdge(aCurve, aT, aTEnd).Edge();
      BRepAlgoAPI_Common aCommon(aPiece, aFace);
      bool               hasSegment = false;
      for (TopExp_Explorer anExp(aCommon.Shape(), TopAbs_EDGE); anExp.More(); anExp.Next())
      {
        double aStart = 0.0, anEnd = 0.0;
        BRep_Tool::Range(TopoDS::Edge(anExp.Current()), aStart, anEnd);
        aSegments.emplace_back(aStart, anEnd);
        hasSegment = true;
      }
      if (!hasSegment)
      {
        const BRepExtrema_DistShapeShape aDist(aPiece, aFace);
        if (aDist.IsDone() && aDist.Value() <= aTol)
        {
          addContact(edgeParameter(aDist, true, 1, aPiece));
        }
      }
    }
    for (int i = 1; i <= aParts.Length(); ++i)
    {
      const IntTools_CommonPrt& aPart = aParts.Value(i);
      if (aPart.Type() != TopAbs_EDGE)
      {
        addContact(aPart.VertexParameter1());
      }
    }
    // contacts which IntTools misses
    const BRepExtrema_DistShapeShape aDist(anEdge, aFace);
    for (int i = 1; aDist.IsDone() && i <= aDist.NbSolution(); ++i)
    {
      if (aDist.Value() <= aTol)
      {
        addContact(edgeParameter(aDist, true, i, anEdge));
      }
    }

    std::vector<std::pair<double, double>> aHits = aSegments;
    for (double aT : aPoints)
    {
      aHits.emplace_back(aT, aT);
    }
    std::sort(aHits.begin(), aHits.end());

    const occ::handle<ShapeAnalysis_Surface> aSurface =
      new ShapeAnalysis_Surface(BRep_Tool::Surface(aFace));
    std::vector<double> aValues;
    for (const auto& aHit : aHits)
    {
      const gp_Pnt   aStart = pointAt(anEdge, aHit.first);
      const gp_Pnt   anEnd  = pointAt(anEdge, aHit.second);
      const gp_Pnt2d aUV    = aSurface->ValueOfUV(aStart, aTol);
      const gp_Pnt2d aUVEnd = aSurface->ValueOfUV(anEnd, aTol);
      aValues.push_back(aHit.second > aHit.first ? 1.0 : 0.0);
      append(aValues, aStart);
      append(aValues, anEnd);
      aValues.insert(aValues.end(),
                     {aHit.first, aHit.second, aUV.X(), aUV.Y(), aUVEnd.X(), aUVEnd.Y()});
    }
    return publish(aValues, OCCJFX_CURVE_SURFACE_SIZE, theRecords);
  }
  catch (...)
  {
    occjfx::handle_exception();
  }
  return -1;
}

OCCJFX_API int32_t occjfx_analysis_shape_distance(const occ_TopoDS_Shape* theFirst,
                                                  const occ_TopoDS_Shape* theSecond,
                                                  double*                 theResult)
{
  try
  {
    const TopoDS_Shape* aFirst  = reinterpret_cast<const TopoDS_Shape*>(theFirst);
    const TopoDS_Shape* aSecond = reinterpret_cast<const TopoDS_Shape*>(theSecond);
    if (aFirst == nullptr || aFirst->IsNull() || aSecond == nullptr || aSecond->IsNull())
    {
      throw Standard_NullObject("occjfx_analysis: null shape");
    }
    BRepExtrema_DistShapeShape aDist(*aFirst, *aSecond);
    if (!aDist.IsDone() || aDist.NbSolution() < 1)
    {
      throw Standard_ConstructionError("occjfx_analysis: distance computation failed");
    }
    const gp_Pnt aP1 = aDist.PointOnShape1(1);
    const gp_Pnt aP2 = aDist.PointOnShape2(1);
    const double aValues[OCCJFX_SHAPE_DISTANCE_SIZE] =
      {aDist.Value(), aP1.X(), aP1.Y(), aP1.Z(), aP2.X(), aP2.Y(), aP2.Z()};
    std::copy(aValues, aValues + OCCJFX_SHAPE_DISTANCE_SIZE, theResult);
    return aDist.NbSolution();
  }
  catch (...)
  {
    occjfx::handle_exception();
  }
  return -1;
}

OCCJFX_API int32_t occjfx_analysis_distance(const occ_TopoDS_Shape* theEdge,
                                            const occ_TopoDS_Shape* theOther,
                                            double*                 theResult)
{
  try
  {
    const TopoDS_Edge   anEdge = edgeOf(theEdge);
    const TopoDS_Shape* anOther = reinterpret_cast<const TopoDS_Shape*>(theOther);
    const bool isFace = anOther != nullptr && !anOther->IsNull() && anOther->ShapeType() == TopAbs_FACE;
    const TopoDS_Shape aSecond =
      isFace ? TopoDS_Shape(faceOf(theOther)) : TopoDS_Shape(edgeOf(theOther));

    BRepExtrema_DistShapeShape aDist(anEdge, aSecond);
    if (!aDist.IsDone() || aDist.NbSolution() < 1)
    {
      throw Standard_ConstructionError("occjfx_analysis: distance computation failed");
    }
    const gp_Pnt aP1 = aDist.PointOnShape1(1);
    const gp_Pnt aP2 = aDist.PointOnShape2(1);
    double       aT2 = 0.0, aV = 0.0;
    if (!isFace)
    {
      aT2 = edgeParameter(aDist, false, 1, TopoDS::Edge(aSecond));
    }
    else if (aDist.SupportTypeShape2(1) == BRepExtrema_IsInFace)
    {
      aDist.ParOnFaceS2(1, aT2, aV);
    }
    else
    {
      // on the boundary of the face: the support is an edge or a vertex
      ShapeAnalysis_Surface aSurface(BRep_Tool::Surface(TopoDS::Face(aSecond)));
      const gp_Pnt2d        aUV = aSurface.ValueOfUV(aP2, 1.0e-7);
      aT2                       = aUV.X();
      aV                        = aUV.Y();
    }
    const double aValues[OCCJFX_DISTANCE_SIZE] = {aDist.Value(),
                                                  aP1.X(),
                                                  aP1.Y(),
                                                  aP1.Z(),
                                                  aP2.X(),
                                                  aP2.Y(),
                                                  aP2.Z(),
                                                  edgeParameter(aDist, true, 1, anEdge),
                                                  aT2,
                                                  aV};
    std::memcpy(theResult, aValues, sizeof(aValues));
    return aDist.NbSolution();
  }
  catch (...)
  {
    occjfx::handle_exception();
  }
  return -1;
}

OCCJFX_API int32_t occjfx_analysis_project(double                  theX,
                                           double                  theY,
                                           double                  theZ,
                                           const occ_TopoDS_Shape* theTarget,
                                           double*                 theResult,
                                           occ_TopoDS_Shape**      theSupport)
{
  try
  {
    *theSupport = nullptr;
    Projector            aProjector(theTarget);
    const Projector::Hit aHit = aProjector.project(gp_Pnt(theX, theY, theZ));
    const double         aValues[OCCJFX_PROJECTION_SIZE] = {aHit.distance,
                                                            aHit.point.X(),
                                                            aHit.point.Y(),
                                                            aHit.point.Z(),
                                                            aHit.a,
                                                            aHit.b,
                                                            aHit.onBoundary ? 1.0 : 0.0};
    std::memcpy(theResult, aValues, sizeof(aValues));
    *theSupport = newShape(aHit.support);
    return 0;
  }
  catch (...)
  {
    occjfx::handle_exception();
  }
  return -1;
}

OCCJFX_API int32_t occjfx_analysis_deviation(const occ_TopoDS_Shape* theCurves,
                                             const occ_TopoDS_Shape* theTarget,
                                             int32_t                 theSamples,
                                             double*                 theResult,
                                             occ_TopoDS_Shape**      theEdge,
                                             occ_TopoDS_Shape**      theSupport)
{
  try
  {
    *theEdge = *theSupport = nullptr;
    const TopoDS_Shape* aCurves = reinterpret_cast<const TopoDS_Shape*>(theCurves);
    if (aCurves == nullptr || aCurves->IsNull())
    {
      throw Standard_NullObject("occjfx_analysis: null shape");
    }
    if (theSamples < 2)
    {
      throw Standard_ConstructionError("occjfx_analysis: at least 2 samples needed");
    }
    ShapeMap anEdges;
    TopExp::MapShapes(*aCurves, TopAbs_EDGE, anEdges);

    Projector      aProjector(theTarget);
    Projector::Hit aWorst;
    aWorst.distance = -1.0;
    TopoDS_Edge aWorstEdge;
    double      aWorstT = 0.0;
    for (int i = 1; i <= anEdges.Extent(); ++i)
    {
      if (BRep_Tool::Degenerated(TopoDS::Edge(anEdges(i))))
      {
        continue;
      }
      const TopoDS_Edge anEdge =
        edgeOf(reinterpret_cast<const occ_TopoDS_Shape*>(&anEdges(i)));
      const auto distanceAt = [&](double theT) {
        const Projector::Hit aHit = aProjector.project(pointAt(anEdge, theT));
        if (aHit.distance > aWorst.distance)
        {
          aWorst     = aHit;
          aWorstEdge = anEdge;
          aWorstT    = theT;
        }
        return aHit.distance;
      };

      const BRepAdaptor_Curve aCurve(anEdge);
      const int               aNbPieces = aCurve.NbIntervals(GeomAbs_C2);
      NCollection_Array1<double> aBounds(1, aNbPieces + 1);
      aCurve.Intervals(aBounds, GeomAbs_C2);
      std::vector<double> aParams, aDistances;
      for (int aPiece = 1; aPiece <= aNbPieces; ++aPiece)
      {
        const double aFrom = aBounds(aPiece), aStep = (aBounds(aPiece + 1) - aFrom) / (theSamples - 1);
        for (int k = aPiece == 1 ? 0 : 1; k < theSamples; ++k)
        {
          aParams.push_back(aFrom + k * aStep);
          aDistances.push_back(distanceAt(aParams.back()));
        }
      }
      // refine the local maxima (golden section between the neighbouring samples)
      const double aRatio = 0.5 * (std::sqrt(5.0) - 1.0);
      const size_t aNb    = aParams.size();
      for (size_t k = 0; k < aNb; ++k)
      {
        const size_t aPrev = k == 0 ? 0 : k - 1, aNext = k + 1 == aNb ? k : k + 1;
        // nothing to refine where the samples are flat
        if (aDistances[k] < aDistances[aPrev] || aDistances[k] < aDistances[aNext]
            || aDistances[k] - std::min(aDistances[aPrev], aDistances[aNext]) <= Precision::Confusion())
        {
          continue;
        }
        double aLow = aParams[aPrev], aHigh = aParams[aNext];
        double aLeft = aHigh - aRatio * (aHigh - aLow), aRight = aLow + aRatio * (aHigh - aLow);
        double aDLeft = distanceAt(aLeft), aDRight = distanceAt(aRight);
        for (int anIter = 0; anIter < 20; ++anIter)
        {
          if (aDLeft > aDRight)
          {
            aHigh   = aRight;
            aRight  = aLeft;
            aDRight = aDLeft;
            aLeft   = aHigh - aRatio * (aHigh - aLow);
            aDLeft  = distanceAt(aLeft);
          }
          else
          {
            aLow    = aLeft;
            aLeft   = aRight;
            aDLeft  = aDRight;
            aRight  = aLow + aRatio * (aHigh - aLow);
            aDRight = distanceAt(aRight);
          }
        }
      }
    }
    if (aWorstEdge.IsNull())
    {
      throw Standard_ConstructionError("occjfx_analysis: no curves");
    }
    const gp_Pnt aPnt = pointAt(aWorstEdge, aWorstT);
    const double aValues[OCCJFX_DEVIATION_SIZE] = {aWorst.distance,
                                                   aPnt.X(),
                                                   aPnt.Y(),
                                                   aPnt.Z(),
                                                   aWorst.point.X(),
                                                   aWorst.point.Y(),
                                                   aWorst.point.Z(),
                                                   aWorstT,
                                                   aWorst.a,
                                                   aWorst.b,
                                                   aWorst.onBoundary ? 1.0 : 0.0};
    std::memcpy(theResult, aValues, sizeof(aValues));
    *theEdge    = newShape(aWorstEdge);
    *theSupport = newShape(aWorst.support);
    return 0;
  }
  catch (...)
  {
    occjfx::handle_exception();
  }
  return -1;
}

} // extern "C"
