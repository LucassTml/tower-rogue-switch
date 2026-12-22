#include "Clearwing.h"
#include "java/lang/reflect/Field.h"
#include "java/lang/reflect/Method.h"
#include "java/lang/reflect/Constructor.h"
#include "java/lang/IllegalArgumentException.h"
#include "java/lang/reflect/InvocationTargetException.h"


extern "C" {

jobject SM_java_lang_reflect_Array_newInstanceImpl_java_lang_Class_int_R_java_lang_Object(jcontext ctx, jobject type, jint length) {
    return (jobject) createArray(ctx, (jclass) NULL_CHECK(type), length);
}

void SM_java_lang_reflect_Array_set_java_lang_Object_int_java_lang_Object(jcontext ctx, jobject arrayObj, jint index, jobject value) {
    auto array = (jarray) NULL_CHECK(arrayObj);
    if (index >= array->length or index < 0)
        throwIndexOutOfBounds(ctx);
    auto clazz = (jclass)((jclass) arrayObj->clazz)->componentClass;
    if (!clazz->primitive)
        ((jobject *) array->data)[index] = value;
    else if (clazz == &class_byte)
        ((jbyte *) array->data)[index] = unboxByte(ctx, value);
    else if (clazz == &class_short)
        ((jshort *) array->data)[index] = unboxShort(ctx, value);
    else if (clazz == &class_char)
        ((jchar *) array->data)[index] = unboxCharacter(ctx, value);
    else if (clazz == &class_int)
        ((jint *) array->data)[index] = unboxInteger(ctx, value);
    else if (clazz == &class_long)
        ((jlong *) array->data)[index] = unboxLong(ctx, value);
    else if (clazz == &class_float)
        ((jfloat *) array->data)[index] = unboxFloat(ctx, value);
    else if (clazz == &class_double)
        ((jdouble *) array->data)[index] = unboxDouble(ctx, value);
    else if (clazz == &class_boolean)
        ((jbool *) array->data)[index] = unboxBoolean(ctx, value);
}

jobject SM_java_lang_reflect_Array_get_java_lang_Object_int_R_java_lang_Object(jcontext ctx, jobject arrayObj, jint index) {
    auto array = (jarray) NULL_CHECK(arrayObj);
    if (index >= array->length or index < 0)
        throwIndexOutOfBounds(ctx);
    auto clazz = (jclass)((jclass) arrayObj->clazz)->componentClass;
    if (!clazz->primitive)
        return ((jobject *) array->data)[index];
    else if (clazz == &class_byte)
        return boxByte(ctx, ((jbyte *) array->data)[index]);
    else if (clazz == &class_short)
        return boxShort(ctx, ((jshort *) array->data)[index]);
    else if (clazz == &class_char)
        return boxCharacter(ctx, ((jchar *) array->data)[index]);
    else if (clazz == &class_int)
        return boxInteger(ctx, ((jint *) array->data)[index]);
    else if (clazz == &class_long)
        return boxLong(ctx, ((jlong *) array->data)[index]);
    else if (clazz == &class_float)
        return boxFloat(ctx, ((jfloat *) array->data)[index]);
    else if (clazz == &class_double)
        return boxDouble(ctx, ((jdouble *) array->data)[index]);
    else if (clazz == &class_boolean)
        return boxBoolean(ctx, ((jbool *) array->data)[index]);
    return nullptr;
}

jint SM_java_lang_reflect_Array_getLength_java_lang_Object_R_int(jcontext ctx, jobject arrayObj) {
    return ((jarray) NULL_CHECK(arrayObj))->length;
}

jobject SM_java_lang_reflect_Constructor_nativeCreate_java_lang_Class_R_java_lang_Object(jcontext ctx, jobject classObj) {
    return gcAlloc(ctx, (jclass) NULL_CHECK(classObj));
}

jobject M_java_lang_reflect_Field_get_java_lang_Object_R_java_lang_Object(jcontext ctx, jobject self, jobject object) {
    auto field = (java_lang_reflect_Field *) NULL_CHECK(self);
    bool isStatic = field->F_modifiers & 0x8;
    if (isStatic)
        ((static_init_ptr)((jclass)field->F_declaringClass)->staticInitializer)(ctx);
    else
        NULL_CHECK(object);
    auto ptr = isStatic ? (char *) field->F_offset : ((char *) object) + field->F_offset;
    auto fieldClass = (jclass) field->F_type;
    if (!fieldClass->primitive) return *(jobject *) ptr;
    else if (fieldClass == &class_byte) return boxByte(ctx, *(jbyte *) ptr);
    else if (fieldClass == &class_short) return boxShort(ctx, *(jshort *) ptr);
    else if (fieldClass == &class_char) return boxCharacter(ctx, *(jchar *) ptr);
    else if (fieldClass == &class_int) return boxInteger(ctx, *(jint *) ptr);
    else if (fieldClass == &class_long) return boxLong(ctx, *(jlong *) ptr);
    else if (fieldClass == &class_float) return boxFloat(ctx, *(jfloat *) ptr);
    else if (fieldClass == &class_double) return boxDouble(ctx, *(jdouble *) ptr);
    else if (fieldClass == &class_boolean) return boxBoolean(ctx, *(jbool *) ptr);
    else return nullptr;
}

void M_java_lang_reflect_Field_set_java_lang_Object_java_lang_Object(jcontext ctx, jobject self, jobject object, jobject value) {
    auto field = (java_lang_reflect_Field *) NULL_CHECK(self);
    bool isStatic = field->F_modifiers & 0x8;
    if (isStatic)
        ((static_init_ptr)((jclass)field->F_declaringClass)->staticInitializer)(ctx);
    else
        NULL_CHECK(object);
    auto ptr = isStatic ? (char *) field->F_offset : ((char *) object) + field->F_offset;
    auto fieldClass = (jclass) field->F_type;
    if (!fieldClass->primitive) *(jobject *) ptr = value;
    else if (fieldClass == &class_byte) *(jbyte *) ptr = unboxByte(ctx, value);
    else if (fieldClass == &class_short) *(jshort *) ptr = unboxShort(ctx, value);
    else if (fieldClass == &class_char) *(jchar *) ptr = unboxCharacter(ctx, value);
    else if (fieldClass == &class_int) *(jint *) ptr = unboxInteger(ctx, value);
    else if (fieldClass == &class_long) *(jlong *) ptr = unboxLong(ctx, value);
    else if (fieldClass == &class_float) *(jfloat *) ptr = unboxFloat(ctx, value);
    else if (fieldClass == &class_double) *(jdouble *) ptr = unboxDouble(ctx, value);
    else if (fieldClass == &class_boolean) *(jbool *) ptr = unboxBoolean(ctx, value);
}

/// Only methods without parameters that return an object or nothing: the game needs no more than an enum's values().
jobject M_java_lang_reflect_Method_invoke_java_lang_Object_Array1_java_lang_Object_R_java_lang_Object(jcontext ctx, jobject self, jobject object, jobject argsObj) {
    auto method = (java_lang_reflect_Method *) NULL_CHECK(self);
    auto owner = (jclass) method->F_declaringClass;
    auto returnType = (jclass) method->F_returnType;
    if (((jarray) method->F_parameterTypes)->length > 0 || (returnType->primitive && returnType != &class_void))
        constructAndThrow<&class_java_lang_IllegalArgumentException, init_java_lang_IllegalArgumentException>(ctx);
    if (method->F_modifiers & 0x8) {
        ((static_init_ptr) owner->staticInitializer)(ctx);
        auto result = ((jobject (*)(jcontext)) method->F_address)(ctx);
        return returnType == &class_void ? nullptr : result;
    }
    NULL_CHECK(object);
    auto func = owner->access & 0x200 ? resolveInterfaceMethod(ctx, owner, (int) method->F_offset, object) : ((void **) object->vtable)[method->F_offset];
    auto result = ((jobject (*)(jcontext, jobject)) func)(ctx, object);
    return returnType == &class_void ? nullptr : result;
}

}
