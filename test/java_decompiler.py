#!/usr/bin/env python3
"""
Java .class文件反编译器
使用简单的字节码解析来提取类的基本结构
"""
import sys
import struct
import os

def read_utf8_constant(data, pos):
    """读取UTF-8常量"""
    if pos + 2 > len(data):
        return None, pos
    length = struct.unpack('>H', data[pos:pos+2])[0]
    pos += 2
    if pos + length > len(data):
        return None, pos
    try:
        return data[pos:pos+length].decode('utf-8'), pos + length
    except:
        return None, pos + length

def decompile_class(filename):
    """简单的Java .class文件反编译"""
    try:
        with open(filename, 'rb') as f:
            data = f.read()
            
        if len(data) < 10:
            return "文件太小"
            
        # 检查魔数
        magic = struct.unpack('>I', data[:4])[0]
        if magic != 0xCAFEBABE:
            return "不是有效的Java .class文件"
            
        # 读取版本
        minor_version = struct.unpack('>H', data[4:6])[0]
        major_version = struct.unpack('>H', data[6:8])[0]
        
        # 读取常量池
        constant_pool_count = struct.unpack('>H', data[8:10])[0]
        
        # 存储常量池
        constants = [None]  # 索引从1开始
        pos = 10
        
        for i in range(1, constant_pool_count):
            if pos >= len(data):
                break
                
            tag = data[pos]
            pos += 1
            
            if tag == 1:  # CONSTANT_Utf8
                utf8_str, pos = read_utf8_constant(data, pos)
                constants.append(('utf8', utf8_str))
            elif tag == 7:  # CONSTANT_Class
                if pos + 2 > len(data):
                    break
                name_index = struct.unpack('>H', data[pos:pos+2])[0]
                pos += 2
                constants.append(('class', name_index))
            elif tag == 8:  # CONSTANT_String
                if pos + 2 > len(data):
                    break
                string_index = struct.unpack('>H', data[pos:pos+2])[0]
                pos += 2
                constants.append(('string', string_index))
            elif tag == 9:  # CONSTANT_Fieldref
                if pos + 4 > len(data):
                    break
                class_index = struct.unpack('>H', data[pos:pos+2])[0]
                name_and_type_index = struct.unpack('>H', data[pos+2:pos+4])[0]
                pos += 4
                constants.append(('fieldref', class_index, name_and_type_index))
            elif tag == 10:  # CONSTANT_Methodref
                if pos + 4 > len(data):
                    break
                class_index = struct.unpack('>H', data[pos:pos+2])[0]
                name_and_type_index = struct.unpack('>H', data[pos+2:pos+4])[0]
                pos += 4
                constants.append(('methodref', class_index, name_and_type_index))
            elif tag == 11:  # CONSTANT_InterfaceMethodref
                if pos + 4 > len(data):
                    break
                class_index = struct.unpack('>H', data[pos:pos+2])[0]
                name_and_type_index = struct.unpack('>H', data[pos+2:pos+4])[0]
                pos += 4
                constants.append(('interfacemethodref', class_index, name_and_type_index))
            elif tag == 12:  # CONSTANT_NameAndType
                if pos + 4 > len(data):
                    break
                name_index = struct.unpack('>H', data[pos:pos+2])[0]
                descriptor_index = struct.unpack('>H', data[pos+2:pos+4])[0]
                pos += 4
                constants.append(('nameandtype', name_index, descriptor_index))
            else:
                # 跳过未知类型
                if tag in [3, 4]:  # Integer, Float
                    pos += 4
                elif tag in [5, 6]:  # Long, Double
                    pos += 8
                    constants.append(None)  # 占位符
                    i += 1
                elif tag == 15:  # MethodHandle
                    pos += 3
                elif tag == 16:  # MethodType
                    pos += 2
                elif tag == 18:  # InvokeDynamic
                    pos += 4
                else:
                    break
                constants.append(None)
                continue
                
        # 读取访问标志
        if pos + 2 > len(data):
            return "文件数据不完整"
        access_flags = struct.unpack('>H', data[pos:pos+2])[0]
        pos += 2
        
        # 读取this_class
        if pos + 2 > len(data):
            return "文件数据不完整"
        this_class = struct.unpack('>H', data[pos:pos+2])[0]
        pos += 2
        
        # 读取super_class
        if pos + 2 > len(data):
            return "文件数据不完整"
        super_class = struct.unpack('>H', data[pos:pos+2])[0]
        pos += 2
        
        # 生成反编译输出
        output = []
        output.append(f"// Java版本: {major_version}.{minor_version}")
        output.append("")
        
        # 获取类名
        if this_class < len(constants) and constants[this_class]:
            if constants[this_class][0] == 'class':
                class_name_index = constants[this_class][1]
                if class_name_index < len(constants) and constants[class_name_index]:
                    class_name = constants[class_name_index][1]
                    output.append(f"// 类名: {class_name}")
        
        # 获取父类名
        if super_class > 0 and super_class < len(constants) and constants[super_class]:
            if constants[super_class][0] == 'class':
                super_name_index = constants[super_class][1]
                if super_name_index < len(constants) and constants[super_name_index]:
                    super_name = constants[super_name_index][1]
                    output.append(f"// 父类: {super_name}")
        
        output.append("")
        output.append("// 关键字符串常量:")
        
        # 输出相关的字符串常量
        for i, const in enumerate(constants):
            if const and const[0] == 'utf8' and const[1]:
                string_val = const[1]
                if any(keyword in string_val.lower() for keyword in 
                      ['send', 'mention', 'notification', 'action', 'claude', 'method']):
                    output.append(f"//   {i}: \"{string_val}\"")
        
        output.append("")
        output.append("// 方法引用:")
        
        # 输出方法引用
        for i, const in enumerate(constants):
            if const and const[0] == 'methodref':
                class_index, name_and_type_index = const[1], const[2]
                if (class_index < len(constants) and constants[class_index] and
                    name_and_type_index < len(constants) and constants[name_and_type_index]):
                    
                    # 获取类名
                    if constants[class_index][0] == 'class':
                        class_name_index = constants[class_index][1]
                        if class_name_index < len(constants) and constants[class_name_index]:
                            class_name = constants[class_name_index][1]
                            
                            # 获取方法名和描述符
                            if constants[name_and_type_index][0] == 'nameandtype':
                                name_index, desc_index = constants[name_and_type_index][1], constants[name_and_type_index][2]
                                if (name_index < len(constants) and constants[name_index] and
                                    desc_index < len(constants) and constants[desc_index]):
                                    method_name = constants[name_index][1]
                                    method_desc = constants[desc_index][1]
                                    
                                    if any(keyword in method_name.lower() for keyword in 
                                          ['send', 'mention', 'notification', 'action']):
                                        output.append(f"//   {class_name}.{method_name}{method_desc}")
        
        return "\n".join(output)
        
    except Exception as e:
        return f"反编译出错: {e}"

def main():
    if len(sys.argv) != 2:
        print("用法: python java_decompiler.py <path_to_class_file>")
        sys.exit(1)
        
    filename = sys.argv[1]
    if not os.path.exists(filename):
        print(f"文件不存在: {filename}")
        sys.exit(1)
        
    result = decompile_class(filename)
    print(result)

if __name__ == "__main__":
    main()