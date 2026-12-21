// occjfx offscreen viewer: OpenCascade V3d/AIS rendering into memory for JavaFX.
//
// How it works
//  - OCCT needs a native window to create its OpenGL context. A small X11 window (Xw_Window) or,
//    on Windows, a popup window (WNT_Window) is created but never mapped, i.e. it never appears
//    on screen.
//  - The V3d_View is attached to an Aspect_NeutralWindow that shares the native handle and
//    framebuffer configuration of that hidden window, but whose size can be set freely: it
//    follows the size of the JavaFX node.
//  - The view renders into a persistent offscreen framebuffer object (FBO) of that size; after
//    every frame the FBO is read back (BufferDump) and copied as BGRA into the caller's memory,
//    e.g. the ByteBuffer behind a JavaFX PixelBuffer / WritableImage.
//  - Navigation (rotate / pan / zoom), dynamic highlighting and picking are provided by
//    AIS_ViewController, fed with the mouse events forwarded from JavaFX.
//
// This mirrors the approach of the OpenCascade <-> VTK bridge (IVtk), where OCCT data is drawn
// by another rendering system, but keeps the native OCCT renderer and exchanges pixels instead.

#include "occjfx_viewer.h"
#include "occjfx_attributed.hxx"

#include <AIS_InteractiveContext.hxx>
#include <AIS_Shape.hxx>
#include <AIS_TextLabel.hxx>
#include <AIS_ViewController.hxx>
#include <Aspect_DisplayConnection.hxx>
#include <Aspect_NeutralWindow.hxx>
#include <Aspect_ScrollDelta.hxx>
#include <BRepBndLib.hxx>
#include <Bnd_Box.hxx>
#include <Graphic3d_Camera.hxx>
#include <gp.hxx>
#include <Graphic3d_RenderingParams.hxx>
#include <Image_PixMap.hxx>
#include <Message.hxx>
#include <Standard_NullObject.hxx>
#include <StdSelect_BRepOwner.hxx>
#include <StdSelect_ViewerSelector3d.hxx>
#include <Standard_OutOfRange.hxx>
#include <Standard_ProgramError.hxx>
#include <OpenGl_Context.hxx>
#include <OpenGl_GraphicDriver.hxx>
#include <OpenGl_ShaderManager.hxx>
#include <OpenGl_ShaderProgram.hxx>
#include <Message.hxx>
#include <Message_Messenger.hxx>
#include <Message_Printer.hxx>
#include <V3d_AmbientLight.hxx>
#include <V3d_DirectionalLight.hxx>
#include <Prs3d_Drawer.hxx>
#include <Prs3d_LineAspect.hxx>
#include <Quantity_Color.hxx>
#include <TopoDS_Shape.hxx>
#include <V3d_View.hxx>
#include <V3d_Viewer.hxx>
#if defined(_WIN32)
  #include <windows.h>
  #include <WNT_WClass.hxx>
  #include <WNT_Window.hxx>
#else
  #include <Xw_Window.hxx>
#endif

#include <algorithm>
#include <cstring>
#include <map>
#include <string>

namespace
{
Aspect_VKeyMouse toOcctButtons(int32_t theButtons)
{
  Aspect_VKeyMouse aButtons = Aspect_VKeyMouse_NONE;
  if ((theButtons & OCCJFX_MOUSE_LEFT) != 0)
  {
    aButtons |= Aspect_VKeyMouse_LeftButton;
  }
  if ((theButtons & OCCJFX_MOUSE_MIDDLE) != 0)
  {
    aButtons |= Aspect_VKeyMouse_MiddleButton;
  }
  if ((theButtons & OCCJFX_MOUSE_RIGHT) != 0)
  {
    aButtons |= Aspect_VKeyMouse_RightButton;
  }
  return aButtons;
}

Aspect_VKeyFlags toOcctFlags(int32_t theModifiers)
{
  Aspect_VKeyFlags aFlags = Aspect_VKeyFlags_NONE;
  if ((theModifiers & OCCJFX_MOD_SHIFT) != 0)
  {
    aFlags |= Aspect_VKeyFlags_SHIFT;
  }
  if ((theModifiers & OCCJFX_MOD_CTRL) != 0)
  {
    aFlags |= Aspect_VKeyFlags_CTRL;
  }
  if ((theModifiers & OCCJFX_MOD_ALT) != 0)
  {
    aFlags |= Aspect_VKeyFlags_ALT;
  }
  if ((theModifiers & OCCJFX_MOD_META) != 0)
  {
    aFlags |= Aspect_VKeyFlags_META;
  }
  return aFlags;
}

Quantity_Color rgb(double theR, double theG, double theB)
{
  auto aClamp = [](double theV) { return std::min(1.0, std::max(0.0, theV)); };
  return Quantity_Color(aClamp(theR), aClamp(theG), aClamp(theB), Quantity_TOC_sRGB);
}
} // namespace

//! The viewer: OCCT viewer objects plus the AIS_ViewController input handling.
namespace
{
//! Collects the messages sent while shader programs are compiled.
class occjfx_CollectingPrinter : public Message_Printer
{
public:
  occjfx_CollectingPrinter() { SetTraceLevel(Message_Warning); }

  const std::string& Text() const { return myText; }

  DEFINE_STANDARD_RTTI_INLINE(occjfx_CollectingPrinter, Message_Printer)

protected:
  void send(const TCollection_AsciiString& theString, const Message_Gravity theGravity) const override
  {
    if (theGravity < Message_Warning)
    {
      return;
    }
    // OpenCascade also sends the whole source with line numbers: keep only the logs
    const char* aText = theString.ToCString();
    if (std::strstr(aText, "Failed to") == nullptr && std::strstr(aText, "log") == nullptr
        && std::strstr(aText, "Error") == nullptr)
    {
      return;
    }
    myText += aText;
    myText += "\n";
  }

private:
  mutable std::string myText;
};
} // namespace

struct occjfx_viewer : public AIS_ViewController
{
  occ::handle<Aspect_DisplayConnection>             myDisplay;
  occ::handle<OpenGl_GraphicDriver>                 myDriver;
  occ::handle<V3d_Viewer>                           myViewer;
  occ::handle<V3d_View>                             myView;
  occ::handle<AIS_InteractiveContext>               myContext;
  occ::handle<Aspect_Window>                        myHiddenWindow;
  occ::handle<Aspect_NeutralWindow>                 myWindow;
  occ::handle<Standard_Transient>                   myFbo;
  Image_PixMap                                      myImage;
  std::map<int32_t, occ::handle<AIS_Shape>>         myObjects;
  //! objects other than shapes shown with display(): text labels and objects displayed from Java
  std::map<int32_t, occ::handle<AIS_InteractiveObject>> myOthers;
  occ::handle<occjfx_ShaderSet>                     myShaders = new occjfx_ShaderSet();
  NCollection_DataMap<unsigned int, AIS_MouseGesture> myDefaultGestures;
  int32_t                                           myNextId        = 1;
  int32_t                                           myWidth         = 0;
  int32_t                                           myHeight        = 0;
  int32_t                                           mySelectionMode = -1;
  bool                                              myToRender      = true;
  std::string                                       myGlInfo;
  std::string                                       myShaderLog;

  occjfx_viewer(int32_t theWidth, int32_t theHeight)
  {
    myWidth  = std::max(1, theWidth);
    myHeight = std::max(1, theHeight);

    myDisplay = new Aspect_DisplayConnection();
    myDriver  = new OpenGl_GraphicDriver(myDisplay, false);
    // the window is never shown: no buffer swaps, no vsync
    myDriver->ChangeOptions().buffersNoSwap      = true;
    myDriver->ChangeOptions().swapInterval       = 0;
    myDriver->ChangeOptions().buffersOpaqueAlpha = true;

    myViewer = new V3d_Viewer(myDriver);
    myViewer->SetDefaultLights();
    myViewer->SetLightOn();

    myContext = new AIS_InteractiveContext(myViewer);
    myContext->SetDisplayMode(AIS_Shaded, false);
    myContext->SetAutomaticHilight(true);
    myContext->DefaultDrawer()->SetFaceBoundaryDraw(true);
    myContext->DefaultDrawer()->FaceBoundaryAspect()->SetColor(Quantity_NOC_GRAY20);
    myContext->DefaultDrawer()->SetIsoOnTriangulation(false);

#if defined(_WIN32)
    // hidden popup window: provides the device context for the WGL context
    static occ::handle<WNT_WClass> aClass =
      new WNT_WClass("occjfx_offscreen", (void*)::DefWindowProcW, CS_OWNDC);
    occ::handle<WNT_Window> aHidden = new WNT_Window("occjfx offscreen", aClass, WS_POPUP, 0, 0, 16, 16);
#else
    // hidden X11 window: provides the GLX framebuffer configuration and drawable for the context
    occ::handle<Xw_Window> aHidden = new Xw_Window(myDisplay, "occjfx offscreen", 0, 0, 16, 16);
#endif
    aHidden->SetVirtual(true);
    myHiddenWindow = aHidden;

    myWindow = new Aspect_NeutralWindow();
    myWindow->SetNativeHandles(myHiddenWindow->NativeHandle(), 0, myHiddenWindow->NativeFBConfig());
    myWindow->SetVirtual(true);
    myWindow->SetSize(myWidth, myHeight);

    myView = myViewer->CreateView();
    myView->SetImmediateUpdate(false);
    myView->SetWindow(myWindow);
    myView->SetBgGradientColors(rgb(0.86, 0.89, 0.94), rgb(0.42, 0.47, 0.56), Aspect_GradientFillMethod_Vertical, false);
    myView->TriedronDisplay(Aspect_TOTP_LEFT_LOWER, Quantity_NOC_GOLD, 0.08, V3d_ZBUFFER);
    myView->ChangeRenderingParams().NbMsaaSamples           = 4;
    myView->ChangeRenderingParams().IsAntialiasingEnabled   = true;
    myView->ChangeRenderingParams().ToShowStats             = false;
    myView->SetProj(V3d_XposYnegZpos);
    myView->Camera()->SetProjectionType(Graphic3d_Camera::Projection_Orthographic);

    createFbo();
  }

  ~occjfx_viewer() override
  {
    myContext->RemoveAll(false);
    if (!myFbo.IsNull())
    {
      myView->View()->SetFBO(occ::handle<Standard_Transient>());
      myView->View()->FBORelease(myFbo);
    }
    myView->Remove();
  }

  //! (Re)creates the offscreen framebuffer with the current size.
  void createFbo()
  {
    if (!myFbo.IsNull())
    {
      myView->View()->SetFBO(occ::handle<Standard_Transient>());
      myView->View()->FBORelease(myFbo);
    }
    myFbo = myView->View()->FBOCreate(myWidth, myHeight);
    if (myFbo.IsNull())
    {
      throw Standard_ProgramError("occjfx: cannot create an OpenGL framebuffer object");
    }
    myView->View()->SetFBO(myFbo);
    myImage.Clear();
    myImage.InitZero(Image_Format_BGRA, (size_t)myWidth, (size_t)myHeight);
    myView->MustBeResized();
    myView->Invalidate();
    myToRender = true;
  }

  void resize(int32_t theWidth, int32_t theHeight)
  {
    theWidth  = std::max(1, theWidth);
    theHeight = std::max(1, theHeight);
    if (theWidth == myWidth && theHeight == myHeight)
    {
      return;
    }
    myWidth  = theWidth;
    myHeight = theHeight;
    myWindow->SetSize(myWidth, myHeight);
    createFbo();
  }

  void invalidate()
  {
    myView->Invalidate();
    // the scene or the view changed: detect again at the next mouse position, even if it is the
    // same pixel as before (AIS_ViewController skips MoveTo for an unchanged point, which would
    // keep a stale detection and make a click there select nothing)
    ResetPreviousMoveTo();
    myToRender = true;
  }

  bool render(uint8_t* theDst, int32_t theStride)
  {
    myToRender = false;
    // apply queued navigation / highlighting; redraws the (FBO bound) view if invalidated
    FlushViewEvents(myContext, myView, true);
    syncAttributes();
    if (myView->IsInvalidated())
    {
      myView->Redraw();
    }
    else if (myView->IsInvalidatedImmediate())
    {
      myView->RedrawImmediate();
    }
    if (!myView->View()->BufferDump(myImage, Graphic3d_BT_RGBA))
    {
      return false;
    }
    if (myGlInfo.empty())
    {
      NCollection_IndexedDataMap<TCollection_AsciiString, TCollection_AsciiString> aDict;
      myView->DiagnosticInformation(aDict, Graphic3d_DiagnosticInfo_Basic);
      for (NCollection_IndexedDataMap<TCollection_AsciiString, TCollection_AsciiString>::Iterator anIt(aDict);
           anIt.More(); anIt.Next())
      {
        myGlInfo += std::string(anIt.Key().ToCString()) + ": " + anIt.Value().ToCString() + "\n";
      }
    }
    // copy rows and force opaque alpha; Image_PixMap::Row() maps logical rows (0 = top) to
    // memory, whatever the row order of the OpenGL read back is
    const size_t aRowBytes = (size_t)myWidth * 4;
    for (int32_t aRow = 0; aRow < myHeight; ++aRow)
    {
      const uint8_t* aSrc = myImage.Row((size_t)aRow);
      uint8_t*       aOut = theDst + (size_t)aRow * (size_t)theStride;
      std::memcpy(aOut, aSrc, aRowBytes);
      for (size_t aPx = 3; aPx < aRowBytes; aPx += 4)
      {
        aOut[aPx] = 255;
      }
    }
    myToRender = myToRender || toAskNextFrame();
    return true;
  }

  // AIS_ViewController: object picked / selection changed -> new frame
  void OnSelectionChanged(const occ::handle<AIS_InteractiveContext>&, const occ::handle<V3d_View>&) override
  {
    myToRender = true;
  }

  int32_t display(const TopoDS_Shape& theShape,
                  const Quantity_Color& theColor,
                  double                theTransparency,
                  int32_t               theMode,
                  bool                  theIsAttributed = false,
                  int32_t               theRecord       = 0)
  {
    occ::handle<AIS_Shape> aPrs = theIsAttributed ? new occjfx_AttributedShape(theShape, myShaders, theRecord)
                                                  : new AIS_Shape(theShape);
    aPrs->SetColor(theColor);
    // face boundaries are drawn per object (the setting is not inherited once SetColor()
    // gave the object its own drawer aspects)
    aPrs->Attributes()->SetFaceBoundaryDraw(myContext->DefaultDrawer()->FaceBoundaryDraw());
    aPrs->Attributes()->SetFaceBoundaryAspect(new Prs3d_LineAspect(Quantity_NOC_GRAY25, Aspect_TOL_SOLID, 1.0));
    if (theTransparency > 0.0)
    {
      aPrs->SetTransparency(std::min(1.0, theTransparency));
    }
    myContext->Display(aPrs, theMode == OCCJFX_WIREFRAME ? AIS_WireFrame : AIS_Shaded, 0, false);
    applySelectionMode(aPrs);
    const int32_t anId = myNextId++;
    myObjects[anId]    = aPrs;
    invalidate();
    return anId;
  }

  //! Text label at a 3D point, facing the camera with a fixed size in pixels.
  int32_t displayText(const gp_Pnt&                       thePosition,
                      const TCollection_ExtendedString&   theText,
                      const Quantity_Color&               theColor,
                      double                              theHeight,
                      Graphic3d_HorizontalTextAlignment   theHAlign,
                      Graphic3d_VerticalTextAlignment     theVAlign)
  {
    occ::handle<AIS_TextLabel> aLabel = new AIS_TextLabel();
    aLabel->SetText(theText);
    aLabel->SetPosition(thePosition);
    aLabel->SetColor(theColor);
    aLabel->SetHeight(theHeight);
    aLabel->SetZoomable(false);
    aLabel->SetHJustification(theHAlign);
    aLabel->SetVJustification(theVAlign);
    myContext->Display(aLabel, 0, -1, false); // selection mode -1: never picked or highlighted
    const int32_t anId = myNextId++;
    myOthers[anId]     = aLabel;
    invalidate();
    return anId;
  }

  //! Displays an interactive object created by the caller (e.g. from Java through the binding).
  int32_t displayObject(const occ::handle<AIS_InteractiveObject>& theObj, int32_t theMode, bool theSelectable)
  {
    const int aMode = theMode >= 0 ? theMode : theObj->HasDisplayMode() ? theObj->DisplayMode() : theObj->DefaultDisplayMode();
    myContext->Display(theObj, aMode, theSelectable ? 0 : -1, false);
    const int32_t anId = myNextId++;
    myOthers[anId]     = theObj;
    invalidate();
    return anId;
  }

  //! Any displayed object: a shape, a text label or an object displayed with displayObject().
  occ::handle<AIS_InteractiveObject> interactive(int32_t theId) const
  {
    auto aShape = myObjects.find(theId);
    if (aShape != myObjects.end())
    {
      return aShape->second;
    }
    auto anOther = myOthers.find(theId);
    return anOther == myOthers.end() ? occ::handle<AIS_InteractiveObject>() : anOther->second;
  }

  occ::handle<AIS_Shape> object(int32_t theId) const
  {
    auto anIt = myObjects.find(theId);
    return anIt == myObjects.end() ? occ::handle<AIS_Shape>() : anIt->second;
  }

  int32_t idOf(const occ::handle<AIS_InteractiveObject>& theObj) const
  {
    for (const auto& aPair : myObjects)
    {
      if (aPair.second == theObj)
      {
        return aPair.first;
      }
    }
    for (const auto& aPair : myOthers)
    {
      if (aPair.second == theObj)
      {
        return aPair.first;
      }
    }
    return 0;
  }

  void applySelectionMode(const occ::handle<AIS_Shape>& thePrs)
  {
    myContext->Deactivate(thePrs);
    const int aMode = mySelectionMode < 0 ? 0 : AIS_Shape::SelectionMode((TopAbs_ShapeEnum)mySelectionMode);
    myContext->Activate(thePrs, aMode);
  }

  occ::handle<occjfx_AttributedShape> attributed(int32_t theId) const
  {
    return occ::down_cast<occjfx_AttributedShape>(object(theId));
  }

  //! Rebuilds the presentations of all attributed objects (new shader programs).
  //! Uploads changed attribute / entity tables and adapts the alpha mode of attributed objects
  //! (state changes by selection and hover); the groups are synchronized to see the new
  //! texture revision.
  void syncAttributes()
  {
    const bool isUploaded = myShaders->Sync();
    bool       isChanged  = isUploaded;
    for (const auto& aPair : myObjects)
    {
      occjfx_AttributedShape* anObj = dynamic_cast<occjfx_AttributedShape*>(aPair.second.get());
      if (anObj == nullptr)
      {
        continue;
      }
      const bool isAlphaChanged = anObj->UpdateAlphaMode();
      if (isUploaded || isAlphaChanged)
      {
        anObj->SynchronizeAspects();
        isChanged = true;
      }
    }
    if (isChanged)
    {
      myView->Invalidate();
    }
  }

  //! Compiles the custom programs now; the messages go to myShaderLog.
  bool checkShaders()
  {
    myShaderLog.clear();
    const occ::handle<OpenGl_Context>& aCtx = myDriver->GetSharedContext();
    if (aCtx.IsNull() || !aCtx->MakeCurrent())
    {
      myShaderLog = "not checked: no OpenGL context yet (the programs are compiled with the first frame)";
      return true;
    }
    // the messages of the check go only to the collector, not to the console: the caller
    // reports them (e.g. the shader editor's message list)
    occ::handle<occjfx_CollectingPrinter>              aPrinter   = new occjfx_CollectingPrinter();
    const occ::handle<Message_Messenger>&             aMessenger = Message::DefaultMessenger();
    struct PrinterSwap // restores the printers also if compiling throws
    {
      occ::handle<Message_Messenger>                     Messenger;
      NCollection_Sequence<occ::handle<Message_Printer>> Saved;
      ~PrinterSwap() { Messenger->ChangePrinters() = Saved; }
    } aSwap{aMessenger, aMessenger->Printers()};
    aMessenger->ChangePrinters().Clear();
    aMessenger->AddPrinter(aPrinter);
    bool isOk = true;
    for (const occ::handle<Graphic3d_ShaderProgram>& aProxy : {myShaders->FaceProgram(), myShaders->LineProgram()})
    {
      if (aProxy.IsNull())
      {
        continue;
      }
      TCollection_AsciiString           aKey;
      occ::handle<OpenGl_ShaderProgram> aProgram;
      if (aCtx->ShaderManager()->Create(aProxy, aKey, aProgram))
      {
        // only a check: the presentations create (and share) the program when drawing
        aCtx->ShaderManager()->Unregister(aKey, aProgram);
      }
      else
      {
        isOk = false;
      }
    }
    myShaderLog = aPrinter->Text();
    return isOk;
  }

  //! Default lights, or a shadow casting sun (first light) + dimmed headlight + ambient light.
  void setShadowLight(bool theIsOn, const gp_Dir& theDir)
  {
    myViewer->SetDefaultLights();
    if (theIsOn)
    {
      // the sun must be the first light: GLSL indexes the shadow maps by light number
      NCollection_List<occ::handle<V3d_Light>> aDefaults;
      for (NCollection_List<occ::handle<Graphic3d_CLight>>::Iterator anIt(myViewer->DefinedLights()); anIt.More(); anIt.Next())
      {
        aDefaults.Append(anIt.Value());
      }
      for (const occ::handle<V3d_Light>& aLight : aDefaults)
      {
        myViewer->DelLight(aLight);
      }
      occ::handle<V3d_DirectionalLight> aSun = new V3d_DirectionalLight(theDir, Quantity_NOC_WHITE);
      aSun->SetName("sun");
      aSun->SetCastShadows(true);
      aSun->SetIntensity(1.0f);
      myViewer->AddLight(aSun);
      myViewer->SetLightOn(aSun);
      for (const occ::handle<V3d_Light>& aLight : aDefaults)
      {
        if (aLight->Type() == Graphic3d_TypeOfLightSource_Directional)
        {
          aLight->SetIntensity(0.35f); // headlight: only fills the shadows a little
        }
        myViewer->AddLight(aLight);
        myViewer->SetLightOn(aLight);
      }
      myView->ChangeRenderingParams().IsShadowEnabled     = true;
      myView->ChangeRenderingParams().ShadowMapResolution = 2048;
    }
    else
    {
      myViewer->SetLightOn();
    }
    myShaders->SetUniformInt("occjfxShadowLight", theIsOn ? 0 : -1);
    redisplayAttributed();
  }

  void redisplayAttributed()
  {
    for (const auto& aPair : myObjects)
    {
      if (aPair.second->IsKind(STANDARD_TYPE(occjfx_AttributedShape)))
      {
        myContext->Redisplay(aPair.second, false);
      }
    }
    invalidate();
  }

  //! Fills out4 = {id, sub-shape type, sub-shape index, record} for a picked owner.
  bool pickInfo(const occ::handle<SelectMgr_EntityOwner>& theOwner, int32_t* theOut) const
  {
    theOut[0] = 0;
    theOut[1] = OCCJFX_SUBSHAPE_NONE;
    theOut[2] = -1;
    theOut[3] = -1;
    if (theOwner.IsNull())
    {
      return false;
    }
    const occ::handle<AIS_InteractiveObject> anObj = occ::down_cast<AIS_InteractiveObject>(theOwner->Selectable());
    theOut[0]                                       = idOf(anObj);
    const occ::handle<occjfx_AttributedShape> anAttr = occ::down_cast<occjfx_AttributedShape>(anObj);
    const occ::handle<StdSelect_BRepOwner>    aBRep  = occ::down_cast<StdSelect_BRepOwner>(theOwner);
    if (!aBRep.IsNull() && aBRep->ComesFromDecomposition() && aBRep->HasShape())
    {
      const TopAbs_ShapeEnum aType = aBRep->Shape().ShapeType();
      if (aType == TopAbs_FACE || aType == TopAbs_EDGE)
      {
        theOut[1] = (int32_t)aType;
        if (!anAttr.IsNull())
        {
          theOut[2] = anAttr->SubShapeIndex(aBRep->Shape());
        }
      }
    }
    if (!anAttr.IsNull())
    {
      theOut[3] = anAttr->Record((TopAbs_ShapeEnum)(theOut[1] < 0 ? TopAbs_SHAPE : theOut[1]), theOut[2]);
    }
    return theOut[0] != 0;
  }

  //! Positions the i-th selected entity; returns false if out of range.
  bool seekSelected(int32_t theIndex)
  {
    int32_t anI = 0;
    for (myContext->InitSelected(); myContext->MoreSelected(); myContext->NextSelected(), ++anI)
    {
      if (anI == theIndex)
      {
        return true;
      }
    }
    return false;
  }
};

// =============================================================================================
// C API
// =============================================================================================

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

OCCJFX_API occjfx_viewer* occjfx_viewer_create(int32_t theWidth, int32_t theHeight)
{
  OCCJFX_GUARD_BEGIN
  return new occjfx_viewer(theWidth, theHeight);
  OCCJFX_GUARD_END(nullptr)
}

OCCJFX_API void occjfx_viewer_destroy(occjfx_viewer* theViewer)
{
  OCCJFX_GUARD_BEGIN
  delete theViewer;
  return;
  OCCJFX_GUARD_END()
}

OCCJFX_API bool occjfx_viewer_resize(occjfx_viewer* theViewer, int32_t theWidth, int32_t theHeight)
{
  OCCJFX_GUARD_BEGIN
  theViewer->resize(theWidth, theHeight);
  return true;
  OCCJFX_GUARD_END(false)
}

OCCJFX_API int32_t occjfx_viewer_width(const occjfx_viewer* theViewer)
{
  return theViewer->myWidth;
}

OCCJFX_API int32_t occjfx_viewer_height(const occjfx_viewer* theViewer)
{
  return theViewer->myHeight;
}

OCCJFX_API int32_t occjfx_viewer_display(occjfx_viewer*         theViewer,
                                         const occ_TopoDS_Shape* theShape,
                                         double                  theR,
                                         double                  theG,
                                         double                  theB,
                                         double                  theTransparency,
                                         int32_t                 theMode)
{
  OCCJFX_GUARD_BEGIN
  const TopoDS_Shape* aShape = reinterpret_cast<const TopoDS_Shape*>(theShape);
  if (aShape == nullptr || aShape->IsNull())
  {
    throw Standard_NullObject("occjfx_viewer_display: null shape");
  }
  return theViewer->display(*aShape, rgb(theR, theG, theB), theTransparency, theMode);
  OCCJFX_GUARD_END(0)
}

OCCJFX_API bool occjfx_viewer_remove(occjfx_viewer* theViewer, int32_t theId)
{
  OCCJFX_GUARD_BEGIN
  auto anOther = theViewer->myOthers.find(theId);
  if (anOther != theViewer->myOthers.end())
  {
    theViewer->myContext->Remove(anOther->second, false);
    theViewer->myOthers.erase(anOther);
    theViewer->invalidate();
    return true;
  }
  occ::handle<AIS_Shape> aPrs = theViewer->object(theId);
  if (aPrs.IsNull())
  {
    return false;
  }
  theViewer->myContext->Remove(aPrs, false);
  theViewer->myObjects.erase(theId);
  theViewer->invalidate();
  return true;
  OCCJFX_GUARD_END(false)
}

OCCJFX_API int32_t occjfx_viewer_display_text(occjfx_viewer* theViewer,
                                              double         theX,
                                              double         theY,
                                              double         theZ,
                                              const char*    theText,
                                              double         theR,
                                              double         theG,
                                              double         theB,
                                              double         theHeight,
                                              int32_t        theHAlign,
                                              int32_t        theVAlign)
{
  OCCJFX_GUARD_BEGIN
  if (theText == nullptr)
  {
    throw Standard_NullObject("occjfx_viewer_display_text: null text");
  }
  const Graphic3d_HorizontalTextAlignment aH =
    theHAlign == 0 ? Graphic3d_HTA_LEFT : theHAlign == 2 ? Graphic3d_HTA_RIGHT : Graphic3d_HTA_CENTER;
  const Graphic3d_VerticalTextAlignment aV =
    theVAlign == 0 ? Graphic3d_VTA_BOTTOM : theVAlign == 2 ? Graphic3d_VTA_TOP : Graphic3d_VTA_CENTER;
  return theViewer->displayText(gp_Pnt(theX, theY, theZ),
                                TCollection_ExtendedString(theText, true),
                                rgb(theR, theG, theB),
                                theHeight,
                                aH,
                                aV);
  OCCJFX_GUARD_END(0)
}

OCCJFX_API int32_t occjfx_viewer_display_object(occjfx_viewer*             theViewer,
                                                occ_AIS_InteractiveObject* theObject,
                                                int32_t                    theDisplayMode,
                                                bool                       theSelectable)
{
  OCCJFX_GUARD_BEGIN
  occ::handle<AIS_InteractiveObject> anObj(reinterpret_cast<AIS_InteractiveObject*>(theObject));
  if (anObj.IsNull())
  {
    throw Standard_NullObject("occjfx_viewer_display_object: null object");
  }
  if (theViewer->idOf(anObj) != 0)
  {
    throw Standard_ProgramError("occjfx_viewer_display_object: the object is already displayed");
  }
  return theViewer->displayObject(anObj, theDisplayMode, theSelectable);
  OCCJFX_GUARD_END(0)
}

OCCJFX_API void occjfx_viewer_attach(occjfx_viewer* theViewer, occ_AIS_InteractiveObject* theObject)
{
  OCCJFX_GUARD_BEGIN
  AIS_InteractiveObject* anObj = reinterpret_cast<AIS_InteractiveObject*>(theObject);
  if (anObj == nullptr)
  {
    throw Standard_NullObject("occjfx_viewer_attach: null object");
  }
  // links the object's attributes to the context's default attributes, as Display() does
  anObj->SetContext(theViewer->myContext);
  return;
  OCCJFX_GUARD_END()
}

OCCJFX_API bool occjfx_viewer_redisplay(occjfx_viewer* theViewer, int32_t theId)
{
  OCCJFX_GUARD_BEGIN
  occ::handle<AIS_InteractiveObject> anObj = theViewer->interactive(theId);
  if (anObj.IsNull())
  {
    return false;
  }
  theViewer->myContext->Redisplay(anObj, false);
  theViewer->invalidate();
  return true;
  OCCJFX_GUARD_END(false)
}

OCCJFX_API occ_AIS_InteractiveObject* occjfx_viewer_object(occjfx_viewer* theViewer, int32_t theId)
{
  OCCJFX_GUARD_BEGIN
  occ::handle<AIS_InteractiveObject> anObj = theViewer->interactive(theId);
  if (anObj.IsNull())
  {
    return nullptr;
  }
  anObj->IncrementRefCounter(); // one reference for the caller, released with __delete
  return reinterpret_cast<occ_AIS_InteractiveObject*>(anObj.get());
  OCCJFX_GUARD_END(nullptr)
}

OCCJFX_API bool occjfx_viewer_set_color(occjfx_viewer* theViewer, int32_t theId, double theR, double theG, double theB)
{
  OCCJFX_GUARD_BEGIN
  occ::handle<AIS_Shape> aPrs = theViewer->object(theId);
  if (aPrs.IsNull())
  {
    return false;
  }
  theViewer->myContext->SetColor(aPrs, rgb(theR, theG, theB), false);
  theViewer->invalidate();
  return true;
  OCCJFX_GUARD_END(false)
}

OCCJFX_API bool occjfx_viewer_set_transparency(occjfx_viewer* theViewer, int32_t theId, double theTransparency)
{
  OCCJFX_GUARD_BEGIN
  occ::handle<AIS_Shape> aPrs = theViewer->object(theId);
  if (aPrs.IsNull())
  {
    return false;
  }
  theViewer->myContext->SetTransparency(aPrs, std::min(1.0, std::max(0.0, theTransparency)), false);
  theViewer->invalidate();
  return true;
  OCCJFX_GUARD_END(false)
}

OCCJFX_API bool occjfx_viewer_set_object_display_mode(occjfx_viewer* theViewer, int32_t theId, int32_t theMode)
{
  OCCJFX_GUARD_BEGIN
  occ::handle<AIS_Shape> aPrs = theViewer->object(theId);
  if (aPrs.IsNull())
  {
    return false;
  }
  theViewer->myContext->SetDisplayMode(aPrs, theMode == OCCJFX_WIREFRAME ? AIS_WireFrame : AIS_Shaded, false);
  theViewer->invalidate();
  return true;
  OCCJFX_GUARD_END(false)
}

OCCJFX_API void occjfx_viewer_clear(occjfx_viewer* theViewer)
{
  OCCJFX_GUARD_BEGIN
  theViewer->myContext->RemoveAll(false);
  theViewer->myObjects.clear();
  theViewer->myOthers.clear();
  theViewer->myShaders->ResetEntities(); // no attributed object is left
  theViewer->invalidate();
  return;
  OCCJFX_GUARD_END()
}

OCCJFX_API void occjfx_viewer_set_display_mode(occjfx_viewer* theViewer, int32_t theMode)
{
  OCCJFX_GUARD_BEGIN
  theViewer->myContext->SetDisplayMode(theMode == OCCJFX_WIREFRAME ? AIS_WireFrame : AIS_Shaded, false);
  for (const auto& aPair : theViewer->myObjects)
  {
    theViewer->myContext->SetDisplayMode(aPair.second,
                                         theMode == OCCJFX_WIREFRAME ? AIS_WireFrame : AIS_Shaded,
                                         false);
  }
  theViewer->invalidate();
  return;
  OCCJFX_GUARD_END()
}

OCCJFX_API void occjfx_viewer_set_edges_visible(occjfx_viewer* theViewer, bool theVisible)
{
  OCCJFX_GUARD_BEGIN
  theViewer->myContext->DefaultDrawer()->SetFaceBoundaryDraw(theVisible);
  for (const auto& aPair : theViewer->myObjects)
  {
    aPair.second->Attributes()->SetFaceBoundaryDraw(theVisible);
    theViewer->myContext->Redisplay(aPair.second, false);
  }
  theViewer->invalidate();
  return;
  OCCJFX_GUARD_END()
}

OCCJFX_API void occjfx_viewer_fit_all(occjfx_viewer* theViewer)
{
  OCCJFX_GUARD_BEGIN
  theViewer->myView->FitAll(0.05, false);
  theViewer->invalidate();
  return;
  OCCJFX_GUARD_END()
}

OCCJFX_API void occjfx_viewer_set_view(occjfx_viewer* theViewer, int32_t theOrientation)
{
  OCCJFX_GUARD_BEGIN
  V3d_TypeOfOrientation anOrient = V3d_XposYnegZpos;
  switch (theOrientation)
  {
    case OCCJFX_VIEW_FRONT:
      anOrient = V3d_Yneg;
      break;
    case OCCJFX_VIEW_BACK:
      anOrient = V3d_Ypos;
      break;
    case OCCJFX_VIEW_TOP:
      anOrient = V3d_Zpos;
      break;
    case OCCJFX_VIEW_BOTTOM:
      anOrient = V3d_Zneg;
      break;
    case OCCJFX_VIEW_LEFT:
      anOrient = V3d_Xneg;
      break;
    case OCCJFX_VIEW_RIGHT:
      anOrient = V3d_Xpos;
      break;
    default:
      break;
  }
  theViewer->myView->SetProj(anOrient, false);
  theViewer->myView->FitAll(0.05, false);
  theViewer->invalidate();
  return;
  OCCJFX_GUARD_END()
}

OCCJFX_API void occjfx_viewer_set_perspective(occjfx_viewer* theViewer, bool thePerspective)
{
  OCCJFX_GUARD_BEGIN
  theViewer->myView->Camera()->SetProjectionType(thePerspective ? Graphic3d_Camera::Projection_Perspective
                                                                 : Graphic3d_Camera::Projection_Orthographic);
  theViewer->invalidate();
  return;
  OCCJFX_GUARD_END()
}

OCCJFX_API void occjfx_viewer_set_background(occjfx_viewer* theViewer,
                                             double         theTopR,
                                             double         theTopG,
                                             double         theTopB,
                                             double         theBottomR,
                                             double         theBottomG,
                                             double         theBottomB)
{
  OCCJFX_GUARD_BEGIN
  theViewer->myView->SetBgGradientColors(rgb(theTopR, theTopG, theTopB),
                                         rgb(theBottomR, theBottomG, theBottomB),
                                         Aspect_GradientFillMethod_Vertical,
                                         false);
  theViewer->invalidate();
  return;
  OCCJFX_GUARD_END()
}

OCCJFX_API void occjfx_viewer_set_axes_visible(occjfx_viewer* theViewer, bool theVisible)
{
  OCCJFX_GUARD_BEGIN
  if (theVisible)
  {
    theViewer->myView->TriedronDisplay(Aspect_TOTP_LEFT_LOWER, Quantity_NOC_GOLD, 0.08, V3d_ZBUFFER);
  }
  else
  {
    theViewer->myView->TriedronErase();
  }
  theViewer->invalidate();
  return;
  OCCJFX_GUARD_END()
}

OCCJFX_API void occjfx_viewer_set_camera(occjfx_viewer* theViewer,
                                         double         theEyeX,
                                         double         theEyeY,
                                         double         theEyeZ,
                                         double         theCenterX,
                                         double         theCenterY,
                                         double         theCenterZ,
                                         double         theUpX,
                                         double         theUpY,
                                         double         theUpZ,
                                         double         theFovyOrHeight,
                                         bool           thePerspective)
{
  OCCJFX_GUARD_BEGIN
  const gp_Pnt anEye(theEyeX, theEyeY, theEyeZ);
  const gp_Pnt aCenter(theCenterX, theCenterY, theCenterZ);
  if (anEye.Distance(aCenter) <= gp::Resolution())
  {
    throw Standard_ProgramError("occjfx_viewer_set_camera: eye and center coincide");
  }
  const occ::handle<Graphic3d_Camera>& aCam = theViewer->myView->Camera();
  aCam->SetProjectionType(thePerspective ? Graphic3d_Camera::Projection_Perspective
                                         : Graphic3d_Camera::Projection_Orthographic);
  aCam->SetEyeAndCenter(anEye, aCenter);
  aCam->SetUp(gp_Dir(theUpX, theUpY, theUpZ));
  aCam->OrthogonalizeUp();
  if (thePerspective)
  {
    aCam->SetFOVy(std::min(170.0, std::max(1.0, theFovyOrHeight)));
  }
  else if (theFovyOrHeight > 0.0)
  {
    aCam->SetScale(theFovyOrHeight);
  }
  theViewer->myView->Invalidate();
  theViewer->myToRender = true;
  return;
  OCCJFX_GUARD_END()
}

OCCJFX_API void occjfx_viewer_get_camera(occjfx_viewer* theViewer, double* theOut)
{
  OCCJFX_GUARD_BEGIN
  const occ::handle<Graphic3d_Camera>& aCam = theViewer->myView->Camera();
  const gp_Pnt                         anEye   = aCam->Eye();
  const gp_Pnt                         aCenter = aCam->Center();
  const gp_Dir                         anUp    = aCam->Up();
  const double aValues[12] = {anEye.X(),   anEye.Y(),   anEye.Z(),   aCenter.X(),  aCenter.Y(),
                              aCenter.Z(), anUp.X(),    anUp.Y(),    anUp.Z(),     aCam->FOVy(),
                              aCam->Scale(), aCam->IsOrthographic() ? 0.0 : 1.0};
  std::memcpy(theOut, aValues, sizeof(aValues));
  return;
  OCCJFX_GUARD_END()
}

OCCJFX_API bool occjfx_viewer_bounding_box(occjfx_viewer* theViewer, double* theOut)
{
  OCCJFX_GUARD_BEGIN
  Bnd_Box aBox;
  for (const auto& aPair : theViewer->myObjects)
  {
    BRepBndLib::Add(aPair.second->Shape(), aBox);
  }
  if (aBox.IsVoid())
  {
    return false;
  }
  aBox.Get(theOut[0], theOut[1], theOut[2], theOut[3], theOut[4], theOut[5]);
  return true;
  OCCJFX_GUARD_END(false)
}

OCCJFX_API void occjfx_viewer_set_antialiasing(occjfx_viewer* theViewer, int32_t theSamples)
{
  OCCJFX_GUARD_BEGIN
  theViewer->myView->ChangeRenderingParams().NbMsaaSamples         = std::max(0, theSamples);
  theViewer->myView->ChangeRenderingParams().IsAntialiasingEnabled = theSamples > 0;
  theViewer->invalidate();
  return;
  OCCJFX_GUARD_END()
}

OCCJFX_API bool occjfx_viewer_mouse_move(occjfx_viewer* theViewer,
                                         int32_t        theX,
                                         int32_t        theY,
                                         int32_t        theButtons,
                                         int32_t        theModifiers)
{
  OCCJFX_GUARD_BEGIN
  const bool toRedraw = theViewer->UpdateMousePosition(NCollection_Vec2<int>(theX, theY),
                                                       toOcctButtons(theButtons),
                                                       toOcctFlags(theModifiers),
                                                       false);
  // dynamic highlighting is evaluated lazily in FlushViewEvents: always render a frame
  theViewer->myToRender = true;
  return toRedraw || true;
  OCCJFX_GUARD_END(false)
}

OCCJFX_API bool occjfx_viewer_mouse_buttons(occjfx_viewer* theViewer,
                                            int32_t        theX,
                                            int32_t        theY,
                                            int32_t        theButtons,
                                            int32_t        theModifiers)
{
  OCCJFX_GUARD_BEGIN
  theViewer->UpdateMouseButtons(NCollection_Vec2<int>(theX, theY),
                                toOcctButtons(theButtons),
                                toOcctFlags(theModifiers),
                                false);
  theViewer->myToRender = true;
  return true;
  OCCJFX_GUARD_END(false)
}

OCCJFX_API bool occjfx_viewer_mouse_scroll(occjfx_viewer* theViewer, int32_t theX, int32_t theY, double theDelta)
{
  OCCJFX_GUARD_BEGIN
  theViewer->UpdateZoom(Aspect_ScrollDelta(NCollection_Vec2<int>(theX, theY), theDelta));
  theViewer->myToRender = true;
  return true;
  OCCJFX_GUARD_END(false)
}

OCCJFX_API void occjfx_viewer_set_navigation_enabled(occjfx_viewer* theViewer, bool theEnabled)
{
  OCCJFX_GUARD_BEGIN
  if (!theEnabled && !theViewer->MouseGestureMap().IsEmpty())
  {
    theViewer->myDefaultGestures = theViewer->MouseGestureMap();
    theViewer->ChangeMouseGestureMap().Clear();
  }
  else if (theEnabled && theViewer->MouseGestureMap().IsEmpty())
  {
    theViewer->ChangeMouseGestureMap() = theViewer->myDefaultGestures;
  }
  theViewer->SetAllowRotation(theEnabled);
  theViewer->SetAllowPanning(theEnabled);
  theViewer->SetAllowZooming(theEnabled);
  return;
  OCCJFX_GUARD_END()
}

OCCJFX_API void occjfx_viewer_set_selection_mode(occjfx_viewer* theViewer, int32_t theShapeType)
{
  OCCJFX_GUARD_BEGIN
  theViewer->mySelectionMode = theShapeType < 0 || theShapeType > (int32_t)TopAbs_VERTEX ? -1 : theShapeType;
  theViewer->myContext->ClearSelected(false);
  for (const auto& aPair : theViewer->myObjects)
  {
    theViewer->applySelectionMode(aPair.second);
  }
  theViewer->invalidate();
  return;
  OCCJFX_GUARD_END()
}

OCCJFX_API int32_t occjfx_viewer_selection_count(occjfx_viewer* theViewer)
{
  OCCJFX_GUARD_BEGIN
  return theViewer->myContext->NbSelected();
  OCCJFX_GUARD_END(0)
}

OCCJFX_API occ_TopoDS_Shape* occjfx_viewer_selected_shape(occjfx_viewer* theViewer, int32_t theIndex)
{
  OCCJFX_GUARD_BEGIN
  if (!theViewer->seekSelected(theIndex) || !theViewer->myContext->HasSelectedShape())
  {
    return nullptr;
  }
  return reinterpret_cast<occ_TopoDS_Shape*>(new TopoDS_Shape(theViewer->myContext->SelectedShape()));
  OCCJFX_GUARD_END(nullptr)
}

OCCJFX_API int32_t occjfx_viewer_selected_id(occjfx_viewer* theViewer, int32_t theIndex)
{
  OCCJFX_GUARD_BEGIN
  if (!theViewer->seekSelected(theIndex))
  {
    return 0;
  }
  return theViewer->idOf(theViewer->myContext->SelectedInteractive());
  OCCJFX_GUARD_END(0)
}

OCCJFX_API void occjfx_viewer_clear_selection(occjfx_viewer* theViewer)
{
  OCCJFX_GUARD_BEGIN
  theViewer->myContext->ClearSelected(false);
  theViewer->invalidate();
  return;
  OCCJFX_GUARD_END()
}

OCCJFX_API int32_t occjfx_viewer_display_attributed(occjfx_viewer*          theViewer,
                                                    const occ_TopoDS_Shape* theShape,
                                                    double                  theR,
                                                    double                  theG,
                                                    double                  theB,
                                                    double                  theTransparency,
                                                    int32_t                 theMode,
                                                    int32_t                 theRecord)
{
  OCCJFX_GUARD_BEGIN
  const TopoDS_Shape* aShape = reinterpret_cast<const TopoDS_Shape*>(theShape);
  if (aShape == nullptr || aShape->IsNull())
  {
    throw Standard_NullObject("occjfx_viewer_display_attributed: null shape");
  }
  return theViewer->display(*aShape, rgb(theR, theG, theB), theTransparency, theMode, true, theRecord);
  OCCJFX_GUARD_END(0)
}

OCCJFX_API int32_t occjfx_viewer_sub_shape_count(occjfx_viewer* theViewer, int32_t theId, int32_t theType)
{
  OCCJFX_GUARD_BEGIN
  const occ::handle<occjfx_AttributedShape> anObj = theViewer->attributed(theId);
  return anObj.IsNull() ? 0 : anObj->NbSubShapes((TopAbs_ShapeEnum)theType);
  OCCJFX_GUARD_END(0)
}

OCCJFX_API occ_TopoDS_Shape* occjfx_viewer_sub_shape(occjfx_viewer* theViewer, int32_t theId, int32_t theType, int32_t theIndex)
{
  OCCJFX_GUARD_BEGIN
  const occ::handle<occjfx_AttributedShape> anObj = theViewer->attributed(theId);
  if (anObj.IsNull())
  {
    return nullptr;
  }
  const TopoDS_Shape aSub = anObj->SubShape((TopAbs_ShapeEnum)theType, theIndex);
  return aSub.IsNull() ? nullptr : reinterpret_cast<occ_TopoDS_Shape*>(new TopoDS_Shape(aSub));
  OCCJFX_GUARD_END(nullptr)
}

OCCJFX_API bool occjfx_viewer_set_sub_shape_records(occjfx_viewer* theViewer,
                                                    int32_t        theId,
                                                    int32_t        theType,
                                                    const int32_t* theRecords,
                                                    int32_t        theCount)
{
  OCCJFX_GUARD_BEGIN
  const occ::handle<occjfx_AttributedShape> anObj = theViewer->attributed(theId);
  if (anObj.IsNull() || (theType != OCCJFX_SUBSHAPE_FACE && theType != OCCJFX_SUBSHAPE_EDGE))
  {
    return false;
  }
  // only the entity table changes (uploaded with the next frame), the geometry stays
  anObj->SetSubShapeRecords((TopAbs_ShapeEnum)theType, theRecords, theRecords != nullptr ? theCount : 0);
  theViewer->myToRender = true;
  return true;
  OCCJFX_GUARD_END(false)
}

OCCJFX_API bool occjfx_viewer_set_record(occjfx_viewer* theViewer, int32_t theId, int32_t theRecord)
{
  OCCJFX_GUARD_BEGIN
  const occ::handle<occjfx_AttributedShape> anObj = theViewer->attributed(theId);
  if (anObj.IsNull())
  {
    return false;
  }
  anObj->SetDefaultRecord(theRecord);
  theViewer->myToRender = true;
  return true;
  OCCJFX_GUARD_END(false)
}

OCCJFX_API bool occjfx_viewer_set_attribute_table(occjfx_viewer* theViewer,
                                                  const float*   theData,
                                                  int32_t        theNbRecords,
                                                  int32_t        theNbVec4)
{
  OCCJFX_GUARD_BEGIN
  if (theData == nullptr || theNbRecords <= 0 || theNbVec4 <= 0)
  {
    throw Standard_OutOfRange("occjfx_viewer_set_attribute_table: empty table");
  }
  theViewer->myShaders->SetTable(theData, theNbRecords, theNbVec4); // uploaded with the next frame
  theViewer->myToRender = true;
  return true;
  OCCJFX_GUARD_END(false)
}

OCCJFX_API bool occjfx_viewer_set_shader_highlight(occjfx_viewer* theViewer,
                                                  bool           theIsOn,
                                                  const float*   theSelected,
                                                  float          theSelectedTransparency,
                                                  const float*   theHovered,
                                                  float          theHoveredTransparency)
{
  OCCJFX_GUARD_BEGIN
  if (theSelected == nullptr || theHovered == nullptr)
  {
    throw Standard_OutOfRange("occjfx_viewer_set_shader_highlight: colors missing");
  }
  const bool wasOn = theViewer->myShaders->IsShaderHighlight();
  if (theIsOn != wasOn)
  {
    // highlights of the old kind are removed by the old kind
    theViewer->myContext->ClearDetected(false);
    theViewer->myContext->ClearSelected(false);
  }
  theViewer->myShaders->SetShaderHighlight(theIsOn,
                                           NCollection_Vec4<float>(theSelected[0], theSelected[1], theSelected[2], theSelected[3]),
                                           theSelectedTransparency,
                                           NCollection_Vec4<float>(theHovered[0], theHovered[1], theHovered[2], theHovered[3]),
                                           theHoveredTransparency);
  theViewer->invalidate();
  return true;
  OCCJFX_GUARD_END(false)
}

OCCJFX_API bool occjfx_viewer_set_shaders(occjfx_viewer* theViewer,
                                          const char*    theFaceVertex,
                                          const char*    theFaceFragment,
                                          const char*    theLineVertex,
                                          const char*    theLineFragment)
{
  OCCJFX_GUARD_BEGIN
  auto aStr = [](const char* theSrc) { return TCollection_AsciiString(theSrc != nullptr ? theSrc : ""); };
  theViewer->myShaders->SetFaceProgram(aStr(theFaceVertex), aStr(theFaceFragment));
  theViewer->myShaders->SetLineProgram(aStr(theLineVertex), aStr(theLineFragment));
  theViewer->redisplayAttributed();
  return true;
  OCCJFX_GUARD_END(false)
}

OCCJFX_API bool occjfx_viewer_set_shader_uniform(occjfx_viewer* theViewer,
                                                 const char*    theName,
                                                 const float*   theValue,
                                                 int32_t        theNbComp)
{
  OCCJFX_GUARD_BEGIN
  if (theName == nullptr || theValue == nullptr || theNbComp < 0 || theNbComp > 4)
  {
    throw Standard_OutOfRange("occjfx_viewer_set_shader_uniform: bad arguments");
  }
  NCollection_Vec4<float> aValue(0.0f);
  for (int32_t aComp = 0; aComp < std::max(1, theNbComp); ++aComp)
  {
    aValue[aComp] = theValue[aComp];
  }
  theViewer->myShaders->SetUniform(theName, aValue, theNbComp);
  theViewer->invalidate();
  return true;
  OCCJFX_GUARD_END(false)
}

OCCJFX_API bool occjfx_viewer_detected_info(occjfx_viewer* theViewer, int32_t* theOut)
{
  OCCJFX_GUARD_BEGIN
  return theViewer->pickInfo(theViewer->myContext->DetectedOwner(), theOut);
  OCCJFX_GUARD_END(false)
}

OCCJFX_API bool occjfx_viewer_detected_point(occjfx_viewer* theViewer, double* theOut)
{
  OCCJFX_GUARD_BEGIN
  if (theOut == nullptr)
  {
    throw Standard_NullObject("occjfx_viewer_detected_point: output is null");
  }
  const occ::handle<SelectMgr_EntityOwner>& aDetected = theViewer->myContext->DetectedOwner();
  const occ::handle<StdSelect_ViewerSelector3d>& aSelector = theViewer->myContext->MainSelector();
  if (aDetected.IsNull() || aSelector.IsNull())
  {
    return false;
  }
  // pick again at the mouse position: the selector's result of the dynamic highlighting may
  // have been replaced or cleared since (redisplay, other picks)
  const NCollection_Vec2<int>& aMouse = theViewer->LastMousePosition();
  aSelector->Pick(aMouse.x(), aMouse.y(), theViewer->myView);
  // the picked entities are sorted by depth: use the closest hit of the detected owner
  int aRank = 0;
  for (int i = 1; i <= aSelector->NbPicked(); ++i)
  {
    if (aSelector->Picked(i) == aDetected)
    {
      aRank = i;
      break;
    }
  }
  if (aRank == 0)
  {
    return false;
  }
  const gp_Pnt& aPnt = aSelector->PickedData(aRank).Point;
  theOut[0] = aPnt.X();
  theOut[1] = aPnt.Y();
  theOut[2] = aPnt.Z();
  return true;
  OCCJFX_GUARD_END(false)
}

OCCJFX_API bool occjfx_viewer_check_shaders(occjfx_viewer* theViewer)
{
  OCCJFX_GUARD_BEGIN
  return theViewer->checkShaders();
  OCCJFX_GUARD_END(false)
}

OCCJFX_API const char* occjfx_viewer_shader_log(occjfx_viewer* theViewer)
{
  return theViewer->myShaderLog.c_str();
}

OCCJFX_API void occjfx_viewer_set_shader_blending(occjfx_viewer* theViewer, bool theIsOn)
{
  OCCJFX_GUARD_BEGIN
  theViewer->myShaders->SetBlending(theIsOn);
  theViewer->invalidate(); // the next frame adapts the alpha mode (syncAttributes)
  return;
  OCCJFX_GUARD_END()
}

OCCJFX_API void occjfx_viewer_set_shadow_light(occjfx_viewer* theViewer, bool theIsOn, double theDx, double theDy, double theDz)
{
  OCCJFX_GUARD_BEGIN
  const gp_Vec aDir(theDx, theDy, theDz);
  if (theIsOn && aDir.Magnitude() < 1.0e-12)
  {
    throw Standard_OutOfRange("occjfx_viewer_set_shadow_light: zero direction");
  }
  theViewer->setShadowLight(theIsOn, theIsOn ? gp_Dir(aDir) : gp::DZ());
  return;
  OCCJFX_GUARD_END()
}

OCCJFX_API bool occjfx_viewer_selected_info(occjfx_viewer* theViewer, int32_t theIndex, int32_t* theOut)
{
  OCCJFX_GUARD_BEGIN
  if (!theViewer->seekSelected(theIndex))
  {
    return theViewer->pickInfo(occ::handle<SelectMgr_EntityOwner>(), theOut);
  }
  return theViewer->pickInfo(theViewer->myContext->SelectedOwner(), theOut);
  OCCJFX_GUARD_END(false)
}

OCCJFX_API bool occjfx_viewer_render(occjfx_viewer* theViewer, void* theDst, int32_t theStride)
{
  OCCJFX_GUARD_BEGIN
  if (theDst == nullptr || theStride < theViewer->myWidth * 4)
  {
    throw Standard_OutOfRange("occjfx_viewer_render: destination buffer too small");
  }
  return theViewer->render(static_cast<uint8_t*>(theDst), theStride);
  OCCJFX_GUARD_END(false)
}

OCCJFX_API bool occjfx_viewer_needs_render(occjfx_viewer* theViewer)
{
  return theViewer->myToRender;
}

OCCJFX_API const char* occjfx_viewer_gl_info(occjfx_viewer* theViewer)
{
  return theViewer->myGlInfo.c_str();
}

} // extern "C"
