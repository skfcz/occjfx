// occjfx: shapes carrying user attributes for custom GLSL shaders, see occjfx_attributed.hxx.

#include "occjfx_attributed.hxx"

#include <TopExp_Explorer.hxx>

#include <BRepAdaptor_Curve.hxx>
#include <BRepLib_ToolTriangulatedShape.hxx>
#include <BRep_Tool.hxx>
#include <GCPnts_TangentialDeflection.hxx>
#include <Graphic3d_AspectFillArea3d.hxx>
#include <Graphic3d_AspectLine3d.hxx>
#include <Graphic3d_Buffer.hxx>
#include <Graphic3d_Group.hxx>
#include <Graphic3d_IndexBuffer.hxx>
#include <Graphic3d_ShaderAttribute.hxx>
#include <Graphic3d_ShaderObject.hxx>
#include <Graphic3d_TextureParams.hxx>
#include <NCollection_DataMap.hxx>
#include <Prs3d_Drawer.hxx>
#include <Select3D_SensitiveEntity.hxx>
#include <SelectMgr_Selection.hxx>
#include <SelectMgr_SensitiveEntity.hxx>
#include <Poly_Polygon3D.hxx>
#include <Poly_PolygonOnTriangulation.hxx>
#include <Poly_Triangulation.hxx>
#include <Prs3d_Drawer.hxx>
#include <Prs3d_LineAspect.hxx>
#include <Prs3d_Presentation.hxx>
#include <Prs3d_ShadingAspect.hxx>
#include <Standard_ProgramError.hxx>
#include <StdPrs_ToolTriangulatedShape.hxx>
#include <TopExp.hxx>
#include <TopoDS.hxx>
#include <TopoDS_Edge.hxx>
#include <TopoDS_Face.hxx>

#include <algorithm>
#include <cmath>
#include <cstring>

namespace
{
//! Maximum width of the attribute texture (texels); larger tables wrap into more rows.
constexpr int THE_MAX_TEXTURE_WIDTH = 4096;

//! Marker in the alpha of the interior color of attributed aspects: OCCT passes the interior
//! color as uniform occColor, but replaces it by the highlight color (alpha > 0) while the object
//! is highlighted. A shader can thus tell normal (occColor.a == 0) and highlighted drawing apart.
constexpr float THE_NOT_HIGHLIGHTED_ALPHA = 0.0f;

struct FaceVertex
{
  NCollection_Vec3<float> Pos;
  NCollection_Vec3<float> Normal;
  float                   Entity; //!< global number of the face in the entity table
};

struct LineVertex
{
  NCollection_Vec3<float> Pos;
  float                   Entity; //!< global number of the edge in the entity table
};

NCollection_Vec3<float> toVec3(const gp_XYZ& theXYZ)
{
  return NCollection_Vec3<float>((float)theXYZ.X(), (float)theXYZ.Y(), (float)theXYZ.Z());
}

//! Copies an aspect of the drawer, so that shader and texture do not leak into the drawer.
template <class T>
occ::handle<T> copyAspect(const occ::handle<T>& theSrc)
{
  occ::handle<T> aCopy = new T();
  *aCopy               = *theSrc;
  return aCopy;
}
} // namespace

// =============================================================================================
// occjfx_ShaderSet
// =============================================================================================

namespace
{
//! A float RGBA texture without filtering, for texelFetch.
occ::handle<Graphic3d_Texture2D> makeDataTexture(const occ::handle<Image_PixMap>& theImage, Graphic3d_TextureUnit theUnit)
{
  occ::handle<Graphic3d_Texture2D> aTexture = new Graphic3d_Texture2D(theImage);
  aTexture->GetParams()->SetFilter(Graphic3d_TOTF_NEAREST);
  aTexture->GetParams()->SetModulate(false);
  aTexture->GetParams()->SetRepeat(false);
  aTexture->GetParams()->SetTextureUnit(theUnit);
  aTexture->SetMipmapsGeneration(false);
  return aTexture;
}

//! (Re)allocates a float RGBA pixmap, rows top down (memory row r = texelFetch y = r).
void initImage(const occ::handle<Image_PixMap>& theImage, int theWidth, int theHeight)
{
  if (!theImage->InitZero(Image_Format_RGBAF, (size_t)theWidth, (size_t)theHeight))
  {
    throw Standard_ProgramError("occjfx: cannot allocate a data texture");
  }
  theImage->SetTopDown(true);
}
} // namespace

occjfx_ShaderSet::occjfx_ShaderSet()
{
  myTableImage  = new Image_PixMap();
  myEntityImage = new Image_PixMap();
  initImage(myTableImage, 1, 1);
  initImage(myEntityImage, 1, 1);
  myTableTexture  = makeDataTexture(myTableImage, Graphic3d_TextureUnit_0);
  myEntityTexture = makeDataTexture(myEntityImage, Graphic3d_TextureUnit_1);
  myTextures      = new Graphic3d_TextureSet(2);
  myTextures->SetValue(0, myTableTexture);
  myTextures->SetValue(1, myEntityTexture);
  SetUniformInt("occjfxRecordsPerRow", 1);
  SetUniformInt("occjfxVec4PerRecord", 1);
  SetUniformInt("occjfxEntitiesPerRow", 1);
  SetUniformInt("occjfxShadowLight", -1);
  SetShaderHighlight(false, NCollection_Vec4<float>(0.0f), 0.0f, NCollection_Vec4<float>(0.0f), 0.0f);
}

occ::handle<Graphic3d_ShaderProgram> occjfx_ShaderSet::makeProgram(const TCollection_AsciiString& theVert,
                                                                   const TCollection_AsciiString& theFrag,
                                                                   const char*                    theId)
{
  if (theVert.IsEmpty() || theFrag.IsEmpty())
  {
    return occ::handle<Graphic3d_ShaderProgram>();
  }
  occ::handle<Graphic3d_ShaderProgram> aProgram = new Graphic3d_ShaderProgram();
  // a new id for every program: OCCT shares compiled programs by id
  aProgram->SetId(TCollection_AsciiString("occjfx_") + theId + "_" + (++myProgramCounter));
  aProgram->SetHeader("#version 150"); // texelFetch, flat varyings
  aProgram->SetNbLightsMax(8);
  aProgram->SetNbClipPlanesMax(8);
  aProgram->SetNbShadowMaps(1); // occShadowMapSamplers[0]: the sun of occjfx_viewer_set_shadow_light
  aProgram->SetDefaultSampler(true); // declares occSampler0 = the attribute table
  NCollection_Sequence<occ::handle<Graphic3d_ShaderAttribute>> anAttribs;
  anAttribs.Append(new Graphic3d_ShaderAttribute(OCCJFX_ENTITY_ATTRIBUTE, Graphic3d_TOA_CUSTOM));
  aProgram->SetVertexAttributes(anAttribs);
  aProgram->AttachShader(Graphic3d_ShaderObject::CreateFromSource(Graphic3d_TOS_VERTEX, theVert));
  aProgram->AttachShader(Graphic3d_ShaderObject::CreateFromSource(Graphic3d_TOS_FRAGMENT, theFrag));
  pushUniforms(aProgram);
  return aProgram;
}

void occjfx_ShaderSet::SetFaceProgram(const TCollection_AsciiString& theVert, const TCollection_AsciiString& theFrag)
{
  myFaceProgram = makeProgram(theVert, theFrag, "face");
}

void occjfx_ShaderSet::SetLineProgram(const TCollection_AsciiString& theVert, const TCollection_AsciiString& theFrag)
{
  myLineProgram = makeProgram(theVert, theFrag, "line");
}

void occjfx_ShaderSet::SetTable(const float* theData, int theNbRecords, int theNbVec4)
{
  theNbRecords             = std::max(1, theNbRecords);
  theNbVec4                = std::max(1, std::min(theNbVec4, THE_MAX_TEXTURE_WIDTH));
  const int aRecordsPerRow = std::max(1, std::min(theNbRecords, THE_MAX_TEXTURE_WIDTH / theNbVec4));
  const int aWidth         = aRecordsPerRow * theNbVec4;
  const int aHeight        = (theNbRecords + aRecordsPerRow - 1) / aRecordsPerRow;
  initImage(myTableImage, aWidth, aHeight);
  for (int aRec = 0; aRec < theNbRecords; ++aRec)
  {
    const int aRow = aRec / aRecordsPerRow;
    const int aCol = (aRec % aRecordsPerRow) * theNbVec4;
    float*    aDst = reinterpret_cast<float*>(myTableImage->ChangeRawValue((size_t)aRow, (size_t)aCol));
    std::memcpy(aDst, theData + (size_t)aRec * theNbVec4 * 4, sizeof(float) * 4 * theNbVec4);
  }
  SetUniformInt("occjfxRecordsPerRow", aRecordsPerRow);
  SetUniformInt("occjfxVec4PerRecord", theNbVec4);
  myIsTableDirty = true;
}

int occjfx_ShaderSet::AllocateEntities(int theNb)
{
  const int aBase = (int)myEntities.size();
  myEntities.resize(myEntities.size() + (size_t)std::max(0, theNb), NCollection_Vec4<float>(0.0f));
  myIsEntitiesDirty = true;
  return aBase;
}

void occjfx_ShaderSet::ResetEntities()
{
  myEntities.clear();
  myIsEntitiesDirty = true;
}

void occjfx_ShaderSet::SetEntityRecord(int theEntity, int theRecord)
{
  float& aValue = myEntities[theEntity].x();
  if (aValue != (float)theRecord)
  {
    aValue            = (float)theRecord;
    myIsEntitiesDirty = true;
  }
}

void occjfx_ShaderSet::SetEntityState(int theEntity, int theBits, bool theIsOn)
{
  const int aOld = (int)myEntities[theEntity].y();
  const int aNew = theIsOn ? (aOld | theBits) : (aOld & ~theBits);
  if (aNew != aOld)
  {
    myEntities[theEntity].y() = (float)aNew;
    myIsEntitiesDirty         = true;
  }
}

void occjfx_ShaderSet::uploadEntities()
{
  const int aNb     = std::max(1, (int)myEntities.size());
  const int aWidth  = std::min(aNb, THE_MAX_TEXTURE_WIDTH);
  const int aHeight = (aNb + aWidth - 1) / aWidth;
  initImage(myEntityImage, aWidth, aHeight);
  for (size_t anEntity = 0; anEntity < myEntities.size(); ++anEntity)
  {
    float* aDst = reinterpret_cast<float*>(
      myEntityImage->ChangeRawValue(anEntity / (size_t)aWidth, anEntity % (size_t)aWidth));
    std::memcpy(aDst, myEntities[anEntity].GetData(), sizeof(float) * 4);
  }
  SetUniformInt("occjfxEntitiesPerRow", aWidth);
}

bool occjfx_ShaderSet::Sync()
{
  bool isChanged = false;
  if (myIsTableDirty)
  {
    myTableTexture->UpdateRevision(); // re-upload with the new content (and size)
    myIsTableDirty = false;
    isChanged      = true;
  }
  if (myIsEntitiesDirty)
  {
    uploadEntities();
    myEntityTexture->UpdateRevision();
    myIsEntitiesDirty = false;
    isChanged         = true;
  }
  return isChanged;
}

void occjfx_ShaderSet::SetShaderHighlight(bool                           theIsOn,
                                          const NCollection_Vec4<float>& theSelected,
                                          float                          theSelectedTransparency,
                                          const NCollection_Vec4<float>& theHovered,
                                          float                          theHoveredTransparency)
{
  myIsShaderHighlight    = theIsOn;
  mySelectedTransparency = theIsOn ? std::max(0.0f, std::min(1.0f, theSelectedTransparency)) : 0.0f;
  myHoveredTransparency  = theIsOn ? std::max(0.0f, std::min(1.0f, theHoveredTransparency)) : 0.0f;
  SetUniform("occjfxSelectedColor", theSelected, 4);
  SetUniform("occjfxSelectedTransparency", NCollection_Vec4<float>(mySelectedTransparency, 0.0f, 0.0f, 0.0f), 1);
  SetUniform("occjfxHoveredColor", theHovered, 4);
  SetUniform("occjfxHoveredTransparency", NCollection_Vec4<float>(myHoveredTransparency, 0.0f, 0.0f, 0.0f), 1);
}

void occjfx_ShaderSet::SetUniform(const TCollection_AsciiString& theName,
                                  const NCollection_Vec4<float>& theValue,
                                  int                            theNbComp)
{
  auto anIt = std::find_if(myUniforms.begin(), myUniforms.end(), [&](const Uniform& u) { return u.Name == theName; });
  if (anIt == myUniforms.end())
  {
    myUniforms.push_back(Uniform{theName, theValue, theNbComp});
  }
  else
  {
    anIt->Value  = theValue;
    anIt->NbComp = theNbComp;
  }
  // push to the live programs; OCCT applies (and clears) pushed variables when binding them
  for (const occ::handle<Graphic3d_ShaderProgram>& aProgram : {myFaceProgram, myLineProgram})
  {
    if (!aProgram.IsNull())
    {
      pushUniforms(aProgram);
    }
  }
}

void occjfx_ShaderSet::SetUniformInt(const TCollection_AsciiString& theName, int theValue)
{
  SetUniform(theName, NCollection_Vec4<float>((float)theValue, 0.0f, 0.0f, 0.0f), 0);
}

void occjfx_ShaderSet::pushUniforms(const occ::handle<Graphic3d_ShaderProgram>& theProgram) const
{
  for (const Uniform& aUniform : myUniforms)
  {
    switch (aUniform.NbComp)
    {
      case 0:
        theProgram->PushVariableInt(aUniform.Name, (int)aUniform.Value.x());
        break;
      case 1:
        theProgram->PushVariableFloat(aUniform.Name, aUniform.Value.x());
        break;
      case 2:
        theProgram->PushVariableVec2(aUniform.Name, aUniform.Value.xy());
        break;
      case 3:
        theProgram->PushVariableVec3(aUniform.Name, aUniform.Value.xyz());
        break;
      default:
        theProgram->PushVariableVec4(aUniform.Name, aUniform.Value);
        break;
    }
  }
}

void occjfx_ShaderSet::Apply(const occ::handle<Graphic3d_Aspects>& theAspect, bool theIsFace) const
{
  const occ::handle<Graphic3d_ShaderProgram>& aProgram = theIsFace ? myFaceProgram : myLineProgram;
  theAspect->SetShaderProgram(aProgram);
  if (aProgram.IsNull())
  {
    return; // OCCT default rendering
  }
  theAspect->SetTextureSet(myTextures);
  theAspect->SetTextureMapOn(true);
  Quantity_ColorRGBA aColor = theAspect->InteriorColorRGBA();
  aColor.SetAlpha(THE_NOT_HIGHLIGHTED_ALPHA);
  theAspect->SetInteriorColor(aColor);
}

// =============================================================================================
// occjfx_AttributedShape
// =============================================================================================

occjfx_AttributedShape::occjfx_AttributedShape(const TopoDS_Shape&                  theShape,
                                               const occ::handle<occjfx_ShaderSet>& theShaders,
                                               int                                  theRecord)
    : AIS_Shape(theShape),
      myShaders(theShaders),
      myDefaultRecord(theRecord)
{
  TopExp::MapShapes(theShape, TopAbs_FACE, myFaces);
  TopExp::MapShapes(theShape, TopAbs_EDGE, myEdges);
  myEntityBase = myShaders->AllocateEntities(myFaces.Extent() + myEdges.Extent());
  writeRecords();
}

int occjfx_AttributedShape::NbSubShapes(TopAbs_ShapeEnum theType) const
{
  return theType == TopAbs_FACE ? myFaces.Extent() : theType == TopAbs_EDGE ? myEdges.Extent() : 0;
}

int occjfx_AttributedShape::SubShapeIndex(const TopoDS_Shape& theSubShape) const
{
  if (theSubShape.IsNull())
  {
    return -1;
  }
  if (theSubShape.ShapeType() == TopAbs_FACE)
  {
    return myFaces.FindIndex(theSubShape) - 1;
  }
  if (theSubShape.ShapeType() == TopAbs_EDGE)
  {
    return myEdges.FindIndex(theSubShape) - 1;
  }
  return -1;
}

void occjfx_AttributedShape::SetDefaultRecord(int theRecord)
{
  myDefaultRecord = theRecord;
  writeRecords();
}

void occjfx_AttributedShape::SetSubShapeRecords(TopAbs_ShapeEnum theType, const int* theRecords, int theNb)
{
  std::vector<int>& aRecords = theType == TopAbs_FACE ? myFaceRecords : myEdgeRecords;
  aRecords.assign(theRecords, theRecords + std::max(0, theNb));
  writeRecords();
}

void occjfx_AttributedShape::writeRecords()
{
  for (int anIndex = 0; anIndex < myFaces.Extent(); ++anIndex)
  {
    myShaders->SetEntityRecord(faceEntity(anIndex), Record(TopAbs_FACE, anIndex));
  }
  for (int anIndex = 0; anIndex < myEdges.Extent(); ++anIndex)
  {
    myShaders->SetEntityRecord(edgeEntity(anIndex), Record(TopAbs_EDGE, anIndex));
  }
}

int occjfx_AttributedShape::Record(TopAbs_ShapeEnum theType, int theIndex) const
{
  const std::vector<int>* aRecords =
    theType == TopAbs_FACE ? &myFaceRecords : theType == TopAbs_EDGE ? &myEdgeRecords : nullptr;
  if (aRecords != nullptr && theIndex >= 0 && theIndex < (int)aRecords->size() && (*aRecords)[theIndex] >= 0)
  {
    return (*aRecords)[theIndex];
  }
  return myDefaultRecord;
}

void occjfx_AttributedShape::SetOwnerState(const occ::handle<StdSelect_BRepOwner>& theOwner, int theBits, bool theIsOn)
{
  const int anIndex = theOwner->ComesFromDecomposition() ? SubShapeIndex(theOwner->Shape()) : -1;
  if (anIndex < 0)
  {
    for (int anEntity = 0; anEntity < myFaces.Extent() + myEdges.Extent(); ++anEntity)
    {
      myShaders->SetEntityState(myEntityBase + anEntity, theBits, theIsOn);
    }
    return;
  }
  const int anEntity = theOwner->Shape().ShapeType() == TopAbs_FACE ? faceEntity(anIndex) : edgeEntity(anIndex);
  myShaders->SetEntityState(anEntity, theBits, theIsOn);
  updateBoundaryStates();
}

void occjfx_AttributedShape::ClearState(int theBits)
{
  for (int anEntity = 0; anEntity < myFaces.Extent() + myEdges.Extent(); ++anEntity)
  {
    myShaders->SetEntityState(myEntityBase + anEntity, theBits, false);
  }
  updateBoundaryStates();
}

void occjfx_AttributedShape::updateBoundaryStates()
{
  if (myFaceEdges.size() != (size_t)myFaces.Extent())
  {
    myFaceEdges.assign((size_t)myFaces.Extent(), std::vector<int>());
    for (int aFace = 1; aFace <= myFaces.Extent(); ++aFace)
    {
      for (TopExp_Explorer anExp(myFaces(aFace), TopAbs_EDGE); anExp.More(); anExp.Next())
      {
        const int anEdge = myEdges.FindIndex(anExp.Current());
        if (anEdge > 0)
        {
          myFaceEdges[aFace - 1].push_back(anEdge - 1);
        }
      }
    }
  }
  const int aBoundary = occjfx_EntityState_BoundarySelected | occjfx_EntityState_BoundaryHovered;
  std::vector<int> aBits((size_t)myEdges.Extent(), 0);
  for (int aFace = 0; aFace < myFaces.Extent(); ++aFace)
  {
    const int aState = myShaders->EntityState(faceEntity(aFace));
    const int aNew   = ((aState & occjfx_EntityState_Selected) != 0 ? occjfx_EntityState_BoundarySelected : 0)
                     | ((aState & occjfx_EntityState_Hovered) != 0 ? occjfx_EntityState_BoundaryHovered : 0);
    if (aNew != 0)
    {
      for (int anEdge : myFaceEdges[(size_t)aFace])
      {
        aBits[(size_t)anEdge] |= aNew;
      }
    }
  }
  for (int anEdge = 0; anEdge < myEdges.Extent(); ++anEdge)
  {
    myShaders->SetEntityState(edgeEntity(anEdge), aBoundary & ~aBits[(size_t)anEdge], false);
    if (aBits[(size_t)anEdge] != 0)
    {
      myShaders->SetEntityState(edgeEntity(anEdge), aBits[(size_t)anEdge], true);
    }
  }
}

bool occjfx_AttributedShape::UpdateAlphaMode()
{
  // blending is needed while the programs ask for it (SetBlending) or while an entity is drawn
  // transparent by the shader highlighting; aspects of
  // objects with own transparency keep OCCT's automatic mode
  bool toBlend = myShaders->IsBlending();
  if (!toBlend && myShaders->IsShaderHighlight()
      && (myShaders->SelectedTransparency() > 0.0f || myShaders->HoveredTransparency() > 0.0f))
  {
    for (int anEntity = 0; anEntity < myFaces.Extent() + myEdges.Extent() && !toBlend; ++anEntity)
    {
      const int aState = myShaders->EntityState(myEntityBase + anEntity);
      toBlend = ((aState & occjfx_EntityState_Hovered) != 0 && myShaders->HoveredTransparency() > 0.0f)
                || ((aState & occjfx_EntityState_Selected) != 0 && myShaders->SelectedTransparency() > 0.0f);
    }
  }
  if (toBlend == myIsBlended)
  {
    return false;
  }
  myIsBlended = toBlend;
  for (auto& aMode : myAspects)
  {
    for (const occ::handle<Graphic3d_Aspects>& anAspect : aMode.second)
    {
      anAspect->SetAlphaMode(toBlend ? Graphic3d_AlphaMode_Blend : Graphic3d_AlphaMode_BlendAuto);
    }
  }
  return true;
}

void occjfx_AttributedShape::ClearDynamicHighlight(const occ::handle<PrsMgr_PresentationManager>& theMgr)
{
  ClearState(occjfx_EntityState_Hovered);
  AIS_Shape::ClearDynamicHighlight(theMgr);
}

void occjfx_AttributedShape::ComputeSelection(const occ::handle<SelectMgr_Selection>& theSelection, const int theMode)
{
  AIS_Shape::ComputeSelection(theSelection, theMode);
  // replace the owners (one per face / edge / shape) by owners reporting to the shader
  NCollection_DataMap<occ::handle<SelectMgr_EntityOwner>, occ::handle<SelectMgr_EntityOwner>> aReplaced;
  for (const occ::handle<SelectMgr_SensitiveEntity>& anEntity : theSelection->Entities())
  {
    const occ::handle<Select3D_SensitiveEntity>& aSensitive = anEntity->BaseSensitive();
    const occ::handle<SelectMgr_EntityOwner>&    anOwner    = aSensitive->OwnerId();
    occ::handle<StdSelect_BRepOwner>             aBRepOwner = occ::down_cast<StdSelect_BRepOwner>(anOwner);
    if (aBRepOwner.IsNull() || !aBRepOwner->IsKind(STANDARD_TYPE(StdSelect_BRepOwner))
        || aBRepOwner->IsKind(STANDARD_TYPE(occjfx_EntityOwner)))
    {
      continue;
    }
    occ::handle<SelectMgr_EntityOwner> aNew;
    if (!aReplaced.Find(anOwner, aNew))
    {
      aNew = new occjfx_EntityOwner(aBRepOwner, this);
      aReplaced.Bind(anOwner, aNew);
    }
    aSensitive->Set(aNew);
  }
}

void occjfx_AttributedShape::Compute(const occ::handle<PrsMgr_PresentationManager>& thePrsMgr,
                                     const occ::handle<Prs3d_Presentation>&         thePrs,
                                     const int                                      theMode)
{
  if (myshape.IsNull() || (theMode != AIS_WireFrame && theMode != AIS_Shaded))
  {
    AIS_Shape::Compute(thePrsMgr, thePrs, theMode);
    return;
  }
  // the same triangulation as AIS_Shape (it is also used for picking)
  StdPrs_ToolTriangulatedShape::Tessellate(myshape, myDrawer);

  std::vector<occ::handle<Graphic3d_Aspects>>& anAspects = myAspects[theMode];
  anAspects.clear();
  if (theMode == AIS_Shaded)
  {
    addFaces(thePrs, anAspects);
    if (myDrawer->FaceBoundaryDraw())
    {
      addEdges(thePrs, myDrawer->FaceBoundaryAspect()->Aspect(), false, anAspects);
    }
    // edges without face (wires) are always drawn
    addEdges(thePrs, myDrawer->WireAspect()->Aspect(), true, anAspects);
  }
  else
  {
    addEdges(thePrs, myDrawer->WireAspect()->Aspect(), false, anAspects);
  }
  for (const occ::handle<Graphic3d_Aspects>& anAspect : anAspects)
  {
    anAspect->SetAlphaMode(myIsBlended ? Graphic3d_AlphaMode_Blend : Graphic3d_AlphaMode_BlendAuto);
  }
}

void occjfx_AttributedShape::addFaces(const occ::handle<Prs3d_Presentation>&       thePrs,
                                      std::vector<occ::handle<Graphic3d_Aspects>>& theAspects)
{
  // count first: one interleaved buffer and one index buffer for all faces
  int aNbNodes = 0, aNbTris = 0;
  for (int aFaceIter = 1; aFaceIter <= myFaces.Extent(); ++aFaceIter)
  {
    TopLoc_Location                  aLoc;
    const occ::handle<Poly_Triangulation>& aTris = BRep_Tool::Triangulation(TopoDS::Face(myFaces(aFaceIter)), aLoc);
    if (!aTris.IsNull())
    {
      aNbNodes += aTris->NbNodes();
      aNbTris += aTris->NbTriangles();
    }
  }
  if (aNbTris == 0)
  {
    return;
  }

  const Graphic3d_Attribute anAttribs[3] = {{Graphic3d_TOA_POS, Graphic3d_TOD_VEC3},
                                            {Graphic3d_TOA_NORM, Graphic3d_TOD_VEC3},
                                            {Graphic3d_TOA_CUSTOM, Graphic3d_TOD_FLOAT}};
  occ::handle<Graphic3d_Buffer> aBuffer = new Graphic3d_Buffer(Graphic3d_Buffer::DefaultAllocator());
  occ::handle<Graphic3d_IndexBuffer> anIndices = new Graphic3d_IndexBuffer(Graphic3d_Buffer::DefaultAllocator());
  if (!aBuffer->Init(aNbNodes, anAttribs, 3) || !anIndices->Init<int>(aNbTris * 3))
  {
    throw Standard_ProgramError("occjfx: cannot allocate the face buffers");
  }

  int aNodeBase = 0, anIndex = 0;
  for (int aFaceIter = 1; aFaceIter <= myFaces.Extent(); ++aFaceIter)
  {
    const TopoDS_Face&               aFace = TopoDS::Face(myFaces(aFaceIter));
    TopLoc_Location                  aLoc;
    const occ::handle<Poly_Triangulation>& aTris = BRep_Tool::Triangulation(aFace, aLoc);
    if (aTris.IsNull())
    {
      continue;
    }
    BRepLib_ToolTriangulatedShape::ComputeNormals(aFace, aTris);
    const bool     isReversed = aFace.Orientation() == TopAbs_REVERSED;
    const gp_Trsf& aTrsf      = aLoc.Transformation();
    const float    anEntity   = (float)faceEntity(aFaceIter - 1);
    for (int aNode = 1; aNode <= aTris->NbNodes(); ++aNode)
    {
      FaceVertex& aVert = aBuffer->ChangeValue<FaceVertex>(aNodeBase + aNode - 1);
      aVert.Pos         = toVec3(aTris->Node(aNode).Transformed(aTrsf).XYZ());
      gp_Dir aNormal    = aTris->Normal(aNode).Transformed(aTrsf);
      if (isReversed)
      {
        aNormal.Reverse();
      }
      aVert.Normal = toVec3(aNormal.XYZ());
      aVert.Entity = anEntity;
    }
    for (int aTri = 1; aTri <= aTris->NbTriangles(); ++aTri)
    {
      int aN1, aN2, aN3;
      aTris->Triangle(aTri).Get(aN1, aN2, aN3);
      if (isReversed)
      {
        std::swap(aN2, aN3);
      }
      anIndices->SetIndex(anIndex++, aNodeBase + aN1 - 1);
      anIndices->SetIndex(anIndex++, aNodeBase + aN2 - 1);
      anIndices->SetIndex(anIndex++, aNodeBase + aN3 - 1);
    }
    aNodeBase += aTris->NbNodes();
  }

  occ::handle<Graphic3d_AspectFillArea3d> anAspect = copyAspect(myDrawer->ShadingAspect()->Aspect());
  myShaders->Apply(anAspect, true);
  theAspects.push_back(anAspect);
  occ::handle<Graphic3d_Group> aGroup = thePrs->NewGroup();
  aGroup->SetClosed(false);
  aGroup->SetGroupPrimitivesAspect(anAspect);
  aGroup->AddPrimitiveArray(Graphic3d_TOPA_TRIANGLES, anIndices, aBuffer, occ::handle<Graphic3d_BoundBuffer>());
}

void occjfx_AttributedShape::addEdges(const occ::handle<Prs3d_Presentation>& thePrs,
                                      const occ::handle<Graphic3d_Aspects>&  theAspect,
                                      bool                                   theFreeOnly,
                                      std::vector<occ::handle<Graphic3d_Aspects>>& theAspects)
{
  NCollection_IndexedDataMap<TopoDS_Shape, NCollection_List<TopoDS_Shape>, TopTools_ShapeMapHasher> anEdgeFaces;
  TopExp::MapShapesAndAncestors(myshape, TopAbs_EDGE, TopAbs_FACE, anEdgeFaces);
  const double aDeflection = StdPrs_ToolTriangulatedShape::GetDeflection(myshape, myDrawer);
  const double anAngle     = myDrawer->DeviationAngle();

  std::vector<LineVertex> aVerts;
  for (int anEdgeIter = 1; anEdgeIter <= myEdges.Extent(); ++anEdgeIter)
  {
    const TopoDS_Edge& anEdge = TopoDS::Edge(myEdges(anEdgeIter));
    const int          aFaceIndex = anEdgeFaces.FindIndex(anEdge);
    const bool         isFree     = aFaceIndex == 0 || anEdgeFaces(aFaceIndex).IsEmpty();
    if ((theFreeOnly && !isFree) || BRep_Tool::Degenerated(anEdge))
    {
      continue;
    }
    const float anEntity = (float)edgeEntity(anEdgeIter - 1);

    // nodes: the polygon on the face triangulation (matches the shaded faces exactly), the 3D
    // polygon of the edge, or a discretization of its curve
    std::vector<gp_Pnt> aPnts;
    if (!isFree)
    {
      const TopoDS_Face& aFace = TopoDS::Face(anEdgeFaces(aFaceIndex).First());
      TopLoc_Location    aLoc;
      const occ::handle<Poly_Triangulation>& aTris = BRep_Tool::Triangulation(aFace, aLoc);
      if (!aTris.IsNull())
      {
        const occ::handle<Poly_PolygonOnTriangulation>& aPoly = BRep_Tool::PolygonOnTriangulation(anEdge, aTris, aLoc);
        if (!aPoly.IsNull())
        {
          for (int aNode = 1; aNode <= aPoly->NbNodes(); ++aNode)
          {
            aPnts.push_back(aTris->Node(aPoly->Node(aNode)).Transformed(aLoc.Transformation()));
          }
        }
      }
    }
    if (aPnts.empty())
    {
      TopLoc_Location                    aLoc;
      const occ::handle<Poly_Polygon3D>& aPoly = BRep_Tool::Polygon3D(anEdge, aLoc);
      if (!aPoly.IsNull())
      {
        for (int aNode = aPoly->Nodes().Lower(); aNode <= aPoly->Nodes().Upper(); ++aNode)
        {
          aPnts.push_back(aPoly->Nodes().Value(aNode).Transformed(aLoc.Transformation()));
        }
      }
    }
    if (aPnts.empty() && BRep_Tool::IsGeometric(anEdge))
    {
      BRepAdaptor_Curve           aCurve(anEdge);
      GCPnts_TangentialDeflection aDiscr(aCurve, anAngle, aDeflection, 2);
      for (int aPnt = 1; aPnt <= aDiscr.NbPoints(); ++aPnt)
      {
        aPnts.push_back(aDiscr.Value(aPnt));
      }
    }
    for (size_t aPnt = 1; aPnt < aPnts.size(); ++aPnt)
    {
      aVerts.push_back(LineVertex{toVec3(aPnts[aPnt - 1].XYZ()), anEntity});
      aVerts.push_back(LineVertex{toVec3(aPnts[aPnt].XYZ()), anEntity});
    }
  }
  if (aVerts.empty())
  {
    return;
  }

  const Graphic3d_Attribute anAttribs[2] = {{Graphic3d_TOA_POS, Graphic3d_TOD_VEC3},
                                            {Graphic3d_TOA_CUSTOM, Graphic3d_TOD_FLOAT}};
  occ::handle<Graphic3d_Buffer> aBuffer = new Graphic3d_Buffer(Graphic3d_Buffer::DefaultAllocator());
  if (!aBuffer->Init((int)aVerts.size(), anAttribs, 2))
  {
    throw Standard_ProgramError("occjfx: cannot allocate the edge buffer");
  }
  std::memcpy(aBuffer->ChangeData(), aVerts.data(), aVerts.size() * sizeof(LineVertex));

  occ::handle<Graphic3d_AspectLine3d> anAspect = new Graphic3d_AspectLine3d();
  *anAspect                                    = *occ::down_cast<Graphic3d_AspectLine3d>(theAspect);
  myShaders->Apply(anAspect, false);
  theAspects.push_back(anAspect);
  occ::handle<Graphic3d_Group> aGroup = thePrs->NewGroup();
  aGroup->SetGroupPrimitivesAspect(anAspect);
  aGroup->AddPrimitiveArray(Graphic3d_TOPA_SEGMENTS, occ::handle<Graphic3d_IndexBuffer>(), aBuffer,
                            occ::handle<Graphic3d_BoundBuffer>());
}

// =============================================================================================
// occjfx_EntityOwner
// =============================================================================================

occjfx_EntityOwner::occjfx_EntityOwner(const occ::handle<StdSelect_BRepOwner>&    theOriginal,
                                       const occ::handle<occjfx_AttributedShape>& theObject)
    : StdSelect_BRepOwner(theOriginal->Shape(), theObject, theOriginal->Priority(),
                          theOriginal->ComesFromDecomposition())
{
  SetLocation(theOriginal->Location());
}

void occjfx_EntityOwner::HilightWithColor(const occ::handle<PrsMgr_PresentationManager>& thePM,
                                          const occ::handle<Prs3d_Drawer>&               theStyle,
                                          const int                                      theMode)
{
  occjfx_AttributedShape* anObject = object();
  if (anObject == nullptr || !anObject->Shaders()->IsShaderHighlight())
  {
    StdSelect_BRepOwner::HilightWithColor(thePM, theStyle, theMode);
    return;
  }
  // AIS draws dynamic highlighting (hover) in immediate mode, selection in normal mode
  const bool isHover = thePM->IsImmediateModeOn();
  anObject->SetOwnerState(this, isHover ? occjfx_EntityState_Hovered : occjfx_EntityState_Selected, true);
  if (!isHover)
  {
    myIsShaderSelected = true;
  }
}

void occjfx_EntityOwner::Unhilight(const occ::handle<PrsMgr_PresentationManager>& thePM, const int theMode)
{
  if (occjfx_AttributedShape* anObject = object())
  {
    anObject->SetOwnerState(this, occjfx_EntityState_Selected, false);
  }
  myIsShaderSelected = false;
  StdSelect_BRepOwner::Unhilight(thePM, theMode);
}

bool occjfx_EntityOwner::IsHilighted(const occ::handle<PrsMgr_PresentationManager>& thePM, const int theMode) const
{
  return myIsShaderSelected || StdSelect_BRepOwner::IsHilighted(thePM, theMode);
}
