/* Plain C program using the generated OpenCascade C binding. */
#include "occjfx.h"

#include <math.h>
#include <stdio.h>

static int failures = 0;

#define CHECK(cond)                                                       \
  do                                                                      \
  {                                                                       \
    if (!(cond))                                                          \
    {                                                                     \
      fprintf(stderr, "FAILED %s:%d: %s\n", __FILE__, __LINE__, #cond);   \
      ++failures;                                                         \
    }                                                                     \
  } while (0)

int main(void)
{
  /* value classes */
  occ_gp_Pnt* p1 = occ_gp_Pnt__new_2(1.0, 2.0, 3.0);
  occ_gp_Pnt* p2 = occ_gp_Pnt__new_2(4.0, 6.0, 3.0);
  CHECK(fabs(occ_gp_Pnt__Distance(p1, p2) - 5.0) < 1e-12);
  double x = 0, y = 0, z = 0;
  occ_gp_Pnt__Coord_1(p1, &x, &y, &z);
  CHECK(x == 1.0 && y == 2.0 && z == 3.0);

  /* modelling: a box with one corner in p1, volume via BRepGProp */
  occ_BRepPrimAPI_MakeBox* mk = occ_BRepPrimAPI_MakeBox__new_2(p1, 10.0, 20.0, 30.0);
  occ_TopoDS_Shape* box = occ_BRepBuilderAPI_MakeShape__Shape((occ_BRepBuilderAPI_MakeShape*)mk);
  CHECK(box != NULL);
  occ_GProp_GProps* props = occ_GProp_GProps__new();
  occ_BRepGProp__VolumeProperties(box, props);
  CHECK(fabs(occ_GProp_GProps__Mass(props) - 6000.0) < 1e-6);
  CHECK(occ_TopoDS_Shape__ShapeType(box) == occ_TopAbs_SOLID);

  /* exceptions are reported through the error state */
  occ_gp_Dir* d = occ_gp_Dir__new_3(0.0, 0.0, 0.0); /* null vector: gp_Dir raises */
  CHECK(d == NULL);
  CHECK(occjfx_last_error() != NULL);
  printf("expected error: %s (%s)\n", occjfx_last_error(), occjfx_last_error_type());
  occjfx_clear_error();

  CHECK(occjfx_layout_check() == 0);
  printf("binding: %d classes, %d functions\n", occjfx_class_count(), occjfx_function_count());

  occ_GProp_GProps__delete(props);
  occ_TopoDS_Shape__delete(box);
  occ_BRepPrimAPI_MakeBox__delete(mk);
  occ_gp_Pnt__delete(p1);
  occ_gp_Pnt__delete(p2);
  if (failures == 0)
  {
    printf("C binding test passed\n");
  }
  return failures == 0 ? 0 : 1;
}
