// occjfx: shapes carrying user attributes for custom GLSL shaders (internal C++ header).
//
// Two float textures are shared by all attributed objects of a viewer:
// - the attribute table (occSampler0): records of k vec4 values, given by the application;
// - the entity table (occSampler1): one texel per face / edge ("entity") of every attributed
//   object: x = its record, y = its highlight state (bit 0 selected, bit 1 hovered).
// Every vertex carries only the global number of its entity (custom vertex attribute
// "occjfxEntity"). Changing attribute values, record assignments or the highlight state thus
// only re-uploads a texture; the geometry is not rebuilt. Both textures are uploaded lazily,
// once per frame, by occjfx_ShaderSet::Sync().

#ifndef OCCJFX_ATTRIBUTED_HXX
#define OCCJFX_ATTRIBUTED_HXX

#include <AIS_Shape.hxx>
#include <Graphic3d_ShaderProgram.hxx>
#include <Graphic3d_Texture2D.hxx>
#include <Graphic3d_TextureSet.hxx>
#include <Image_PixMap.hxx>
#include <NCollection_IndexedMap.hxx>
#include <StdSelect_BRepOwner.hxx>
#include <TopTools_ShapeMapHasher.hxx>
#include <TopoDS_Shape.hxx>

#include <map>
#include <vector>

//! Name of the custom vertex attribute holding the entity number (float, exact up to 2^24).
#define OCCJFX_ENTITY_ATTRIBUTE "occjfxEntity"

//! Highlight state bits of an entity (y of the entity table).
enum occjfx_EntityState
{
  occjfx_EntityState_Selected         = 1,
  occjfx_EntityState_Hovered          = 2,
  occjfx_EntityState_BoundarySelected = 4, //!< edge bounding a selected face
  occjfx_EntityState_BoundaryHovered  = 8  //!< edge bounding a hovered face
};

//! Shaders, attribute table and entity table shared by all attributed objects of one viewer.
class occjfx_ShaderSet : public Standard_Transient
{
public:
  occjfx_ShaderSet();

  //! Sets the GLSL sources (bodies without #version, OCCT adds its declarations in front).
  //! Empty sources remove the custom program: OCCT's own programs are used then.
  void SetFaceProgram(const TCollection_AsciiString& theVert, const TCollection_AsciiString& theFrag);
  void SetLineProgram(const TCollection_AsciiString& theVert, const TCollection_AsciiString& theFrag);

  const occ::handle<Graphic3d_ShaderProgram>& FaceProgram() const { return myFaceProgram; }
  const occ::handle<Graphic3d_ShaderProgram>& LineProgram() const { return myLineProgram; }

  //! Sets the attribute table: theNbRecords records of theNbVec4 vec4 values each (uploaded
  //! with the next Sync()).
  void SetTable(const float* theData, int theNbRecords, int theNbVec4);

  //! Reserves theNb consecutive entities; returns the number of the first one.
  int AllocateEntities(int theNb);
  //! Forgets all entities (when no attributed object is left).
  void ResetEntities();
  int  NbEntities() const { return (int)myEntities.size(); }

  void SetEntityRecord(int theEntity, int theRecord);
  //! Sets or clears state bits of an entity.
  void SetEntityState(int theEntity, int theBits, bool theIsOn);
  int  EntityState(int theEntity) const { return (int)myEntities[theEntity].y(); }

  //! Uploads changed textures; true if anything was uploaded (then the groups using the
  //! textures must be synchronized, see AIS_InteractiveObject::SynchronizeAspects()).
  bool Sync();

  //! Highlighting by the shader instead of OpenCascade's highlight presentations: selected /
  //! hovered entities get state bits, the shader blends theSelected.rgb (amount theSelected.a)
  //! into their color and applies the transparency.
  void SetShaderHighlight(bool                           theIsOn,
                          const NCollection_Vec4<float>& theSelected,
                          float                          theSelectedTransparency,
                          const NCollection_Vec4<float>& theHovered,
                          float                          theHoveredTransparency);
  bool  IsShaderHighlight() const { return myIsShaderHighlight && !myFaceProgram.IsNull(); }

  //! Blending for all attributed objects (custom programs drawing transparent fragments, e.g.
  //! an x-ray look): they are drawn in the transparent pass, without depth writes.
  void SetBlending(bool theIsOn) { myIsBlending = theIsOn; }
  bool IsBlending() const { return myIsBlending && !myFaceProgram.IsNull(); }
  float SelectedTransparency() const { return mySelectedTransparency; }
  float HoveredTransparency() const { return myHoveredTransparency; }

  //! Texture set: attribute table on unit 0 (occSampler0), entity table on unit 1 (occSampler1).
  const occ::handle<Graphic3d_TextureSet>& Textures() const { return myTextures; }

  //! Pushes a uniform to both programs (kept and pushed again when a program is replaced).
  void SetUniform(const TCollection_AsciiString& theName, const NCollection_Vec4<float>& theValue, int theNbComp);
  void SetUniformInt(const TCollection_AsciiString& theName, int theValue);

  //! Applies the custom program and the textures to an aspect of a face or line group.
  void Apply(const occ::handle<Graphic3d_Aspects>& theAspect, bool theIsFace) const;

  DEFINE_STANDARD_RTTI_INLINE(occjfx_ShaderSet, Standard_Transient)

private:
  occ::handle<Graphic3d_ShaderProgram> makeProgram(const TCollection_AsciiString& theVert,
                                                   const TCollection_AsciiString& theFrag,
                                                   const char*                    theId);
  void pushUniforms(const occ::handle<Graphic3d_ShaderProgram>& theProgram) const;
  void uploadEntities();

  struct Uniform
  {
    TCollection_AsciiString Name;
    NCollection_Vec4<float> Value;
    int                     NbComp; // 1..4 floats, 0 = int
  };

  occ::handle<Graphic3d_ShaderProgram> myFaceProgram;
  occ::handle<Graphic3d_ShaderProgram> myLineProgram;
  occ::handle<Image_PixMap>            myTableImage;
  occ::handle<Graphic3d_Texture2D>     myTableTexture;
  occ::handle<Image_PixMap>            myEntityImage;
  occ::handle<Graphic3d_Texture2D>     myEntityTexture;
  occ::handle<Graphic3d_TextureSet>    myTextures;
  std::vector<Uniform>                 myUniforms;
  std::vector<NCollection_Vec4<float>> myEntities; //!< x record, y state bits
  bool                                 myIsTableDirty    = true;
  bool                                 myIsEntitiesDirty = true;
  bool                                 myIsShaderHighlight     = false;
  bool                                 myIsBlending            = false;
  float                                mySelectedTransparency  = 0.0f;
  float                                myHoveredTransparency   = 0.0f;
  int                                  myProgramCounter  = 0;
};

//! AIS_Shape whose presentation carries the entity number of every face and edge.
class occjfx_AttributedShape : public AIS_Shape
{
public:
  occjfx_AttributedShape(const TopoDS_Shape& theShape, const occ::handle<occjfx_ShaderSet>& theShaders, int theRecord);

  const occ::handle<occjfx_ShaderSet>& Shaders() const { return myShaders; }

  //! Record of the whole object (used where no face / edge record is given).
  int  DefaultRecord() const { return myDefaultRecord; }
  void SetDefaultRecord(int theRecord);

  //! Faces / edges of the shape, numbered from 0 in TopExp::MapShapes order.
  int NbSubShapes(TopAbs_ShapeEnum theType) const;
  //! The index-th face / edge (0-based), null shape if out of range.
  TopoDS_Shape SubShape(TopAbs_ShapeEnum theType, int theIndex) const
  {
    const auto& aMap = theType == TopAbs_FACE ? myFaces : myEdges;
    return (theType == TopAbs_FACE || theType == TopAbs_EDGE) && theIndex >= 0 && theIndex < aMap.Extent()
             ? aMap(theIndex + 1)
             : TopoDS_Shape();
  }
  //! 0-based index of a sub-shape (face or edge) of this object, -1 if not found.
  int SubShapeIndex(const TopoDS_Shape& theSubShape) const;
  //! Sets the records of all faces or edges (theNb values, -1 = default record).
  void SetSubShapeRecords(TopAbs_ShapeEnum theType, const int* theRecords, int theNb);
  //! Record of a face / edge (by index) or of the object (theType other than FACE / EDGE).
  int Record(TopAbs_ShapeEnum theType, int theIndex) const;

  //! Sets / clears state bits of the entities of an owner of this object (a face, an edge or,
  //! for the owner of the whole shape, all of them).
  void SetOwnerState(const occ::handle<StdSelect_BRepOwner>& theOwner, int theBits, bool theIsOn);
  //! Clears state bits of all entities.
  void ClearState(int theBits);

  //! Switches the aspects to blending while entities with transparent highlight exist; true if
  //! the aspects changed (SynchronizeAspects() needed).
  bool UpdateAlphaMode();

  //! Hover highlight is managed by the shader: clears the hovered bits.
  void ClearDynamicHighlight(const occ::handle<PrsMgr_PresentationManager>& theMgr) override;

  DEFINE_STANDARD_RTTI_INLINE(occjfx_AttributedShape, AIS_Shape)

protected:
  void Compute(const occ::handle<PrsMgr_PresentationManager>& thePrsMgr,
               const occ::handle<Prs3d_Presentation>&         thePrs,
               const int                                      theMode) override;

  //! AIS_Shape's selection, with owners that report highlighting to the shader.
  void ComputeSelection(const occ::handle<SelectMgr_Selection>& theSelection, const int theMode) override;

private:
  void addFaces(const occ::handle<Prs3d_Presentation>& thePrs, std::vector<occ::handle<Graphic3d_Aspects>>& theAspects);
  void addEdges(const occ::handle<Prs3d_Presentation>& thePrs,
                const occ::handle<Graphic3d_Aspects>&  theAspect,
                bool                                   theFreeOnly,
                std::vector<occ::handle<Graphic3d_Aspects>>& theAspects);
  void writeRecords();
  //! Sets the boundary bits of the edges from the states of the faces they bound.
  void updateBoundaryStates();
  int  faceEntity(int theIndex) const { return myEntityBase + theIndex; }
  int  edgeEntity(int theIndex) const { return myEntityBase + myFaces.Extent() + theIndex; }

  occ::handle<occjfx_ShaderSet>                                    myShaders;
  NCollection_IndexedMap<TopoDS_Shape, TopTools_ShapeMapHasher>    myFaces;
  NCollection_IndexedMap<TopoDS_Shape, TopTools_ShapeMapHasher>    myEdges;
  std::vector<int>                                                 myFaceRecords;
  std::vector<int>                                                 myEdgeRecords;
  std::vector<std::vector<int>>                                    myFaceEdges; //!< edge indices per face (lazy)
  std::map<int, std::vector<occ::handle<Graphic3d_Aspects>>>       myAspects; //!< per display mode
  int                                                              myDefaultRecord;
  int                                                              myEntityBase;
  bool                                                             myIsBlended = false;
};

//! Owner of a face, an edge or the whole shape of an occjfx_AttributedShape: with shader
//! highlighting, (un)highlighting sets state bits of the entity table instead of drawing an
//! extra highlight presentation.
class occjfx_EntityOwner : public StdSelect_BRepOwner
{
public:
  occjfx_EntityOwner(const occ::handle<StdSelect_BRepOwner>& theOriginal, const occ::handle<occjfx_AttributedShape>& theObject);

  void HilightWithColor(const occ::handle<PrsMgr_PresentationManager>& thePM,
                        const occ::handle<Prs3d_Drawer>&               theStyle,
                        const int                                      theMode) override;
  void Unhilight(const occ::handle<PrsMgr_PresentationManager>& thePM, const int theMode) override;
  bool IsHilighted(const occ::handle<PrsMgr_PresentationManager>& thePM, const int theMode) const override;

  DEFINE_STANDARD_RTTI_INLINE(occjfx_EntityOwner, StdSelect_BRepOwner)

private:
  occjfx_AttributedShape* object() const { return static_cast<occjfx_AttributedShape*>(Selectable().get()); }
  bool                    myIsShaderSelected = false;
};

#endif
