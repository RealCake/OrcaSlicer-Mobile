// Android build shims for optional third-party importers.
//
// OrcaSlicer 2.5.x can import Draco (.drc) and Assimp-backed formats. Neither
// library is provisioned for the Android cross build, so the engine is compiled
// without their implementation files and these definitions keep the remaining
// call sites linkable. Loading such a file reports failure instead of crashing.
//
// To enable either feature, build the dependency for arm64-v8a, add its include
// and library paths in app/CMakeLists.txt, restore the corresponding
// libslic3r/Format/*.cpp source, and delete the matching stub below.

#include <string>

#include "libslic3r/Format/DRC.hpp"

namespace Slic3r {

class TriangleMesh;
class ModelObject;
class Model;
struct TexturedMesh;

// ---- Draco (.drc) ---------------------------------------------------------

bool load_drc(const char * /*path*/, TriangleMesh * /*meshptr*/)
{
    return false;
}

bool load_drc(const char * /*path*/, Model * /*model*/, const char * /*object_name*/)
{
    return false;
}

bool store_drc(const char * /*path*/, TriangleMesh * /*mesh*/, int /*bits*/, int /*speed*/)
{
    return false;
}

bool store_drc(const char * /*path*/, ModelObject * /*model_object*/, int /*bits*/, int /*speed*/)
{
    return false;
}

bool store_drc(const char * /*path*/, Model * /*model*/, int /*bits*/, int /*speed*/)
{
    return false;
}

// ---- Assimp (multi-format textured import) --------------------------------

bool load_assimp_textured_model(const std::string & /*path*/, TexturedMesh & /*out*/,
                                std::string * /*error_message*/)
{
    return false;
}

} // namespace Slic3r
