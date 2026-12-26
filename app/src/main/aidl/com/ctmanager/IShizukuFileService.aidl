package com.ctmanager;

interface IShizukuFileService {
    void destroy() = 16777114;
    String listFiles(String path);
    boolean createDirectory(String parentPath, String name);
    boolean createFile(String parentPath, String name);
    boolean rename(String path, String newName);
    boolean delete(String path);
    boolean copy(String sourcePath, String destinationDirectory);
    boolean move(String sourcePath, String destinationDirectory);
}