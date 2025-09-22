#!/usr/bin/env python3
import sys
import struct

def read_class_strings(filename):
    """简单的Java .class文件字符串提取器"""
    try:
        with open(filename, 'rb') as f:
            data = f.read()
            
        # Java .class文件的魔数是 0xCAFEBABE
        if len(data) < 4 or struct.unpack('>I', data[:4])[0] != 0xCAFEBABE:
            print("不是有效的Java .class文件")
            return
            
        # 跳过版本信息 (8字节)
        pos = 8
        
        # 读取常量池计数
        if pos + 2 > len(data):
            return
        constant_pool_count = struct.unpack('>H', data[pos:pos+2])[0]
        pos += 2
        
        print(f"常量池项目数: {constant_pool_count}")
        
        # 遍历常量池
        for i in range(1, constant_pool_count):
            if pos >= len(data):
                break
                
            tag = data[pos]
            pos += 1
            
            if tag == 1:  # CONSTANT_Utf8
                if pos + 2 > len(data):
                    break
                length = struct.unpack('>H', data[pos:pos+2])[0]
                pos += 2
                
                if pos + length > len(data):
                    break
                    
                try:
                    utf8_str = data[pos:pos+length].decode('utf-8')
                    if any(keyword in utf8_str.lower() for keyword in ['notification', 'mention', 'at_', 'send', 'message']):
                        print(f"字符串 #{i}: {utf8_str}")
                except:
                    pass
                    
                pos += length
            elif tag == 7:  # CONSTANT_Class
                pos += 2
            elif tag == 9 or tag == 10 or tag == 11:  # CONSTANT_Fieldref, CONSTANT_Methodref, CONSTANT_InterfaceMethodref
                pos += 4
            elif tag == 8:  # CONSTANT_String
                pos += 2
            elif tag == 3 or tag == 4:  # CONSTANT_Integer, CONSTANT_Float
                pos += 4
            elif tag == 5 or tag == 6:  # CONSTANT_Long, CONSTANT_Double
                pos += 8
                i += 1  # Long和Double占用两个槽位
            elif tag == 12:  # CONSTANT_NameAndType
                pos += 4
            elif tag == 15:  # CONSTANT_MethodHandle
                pos += 3
            elif tag == 16:  # CONSTANT_MethodType
                pos += 2
            elif tag == 18:  # CONSTANT_InvokeDynamic
                pos += 4
            else:
                # 未知类型，跳过
                print(f"未知常量类型: {tag}")
                break
                
    except Exception as e:
        print(f"读取文件时出错: {e}")

if __name__ == "__main__":
    if len(sys.argv) != 2:
        print("用法: python class_reader.py <path_to_class_file>")
        sys.exit(1)
        
    read_class_strings(sys.argv[1])