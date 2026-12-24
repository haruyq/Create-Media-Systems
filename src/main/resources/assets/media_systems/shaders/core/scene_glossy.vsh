#version 150

// View-dependent glossy/water reflections and clustered DYNAMIC light vertex shader for SceneLights.
// No ternaries inside expressions: Veil compatibility.

in vec3 Position;
in vec2 UV0;
in vec4 Color;
in vec3 Normal;

uniform mat4 ModelViewMat;
uniform mat4 ProjMat;

out vec2 texCoord0;
out vec4 material;
out vec3 localPos;
out vec3 localNormal;

void main() {
    gl_Position = ProjMat * ModelViewMat * vec4(Position, 1.0);
    texCoord0 = UV0;
    material = Color;
    localPos = Position;
    localNormal = Normal;
}
